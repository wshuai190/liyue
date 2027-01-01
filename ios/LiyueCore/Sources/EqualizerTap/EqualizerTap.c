#include "EqualizerTap.h"
#include <math.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>

#define CHANNELS 8
// Gains move in small steps, so that changing them does not click: 12 dB take 35 ms.
#define STEP_DB 0.25f
#define STEP_FRAMES 32

static const double CENTRES[EQ_BANDS] = { 31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000 };
static const double Q = 1.1;

// Shared with the audio thread without a lock. They live as long as the app, so a tap may outlive its song.
static _Atomic float wanted[EQ_BANDS];
static _Atomic float wantedLevel;
static _Atomic uint64_t filtered;

typedef struct { double b0, b1, b2, a1, a2; } Band;

typedef struct {
    int channels;   // 0: a format this filter does not know; the sound passes unchanged
    bool usable[EQ_BANDS];
    double cosine[EQ_BANDS], alpha[EQ_BANDS];
    float gains[EQ_BANDS], level;
    Band bands[EQ_BANDS];
    double s1[CHANNELS][EQ_BANDS], s2[CHANNELS][EQ_BANDS];
} Filter;

static Band peaking(double db, double cosine, double alpha) {
    double a = pow(10, db / 40), a0 = 1 + alpha / a;
    return (Band){ (1 + alpha * a) / a0, -2 * cosine / a0, (1 - alpha * a) / a0, -2 * cosine / a0, (1 - alpha / a) / a0 };
}
// A band near or above half the sample rate would be unstable.
static bool fits(int band, double rate) { return CENTRES[band] < rate * 0.45; }

double eq_centre(int band) { return CENTRES[band]; }

double eq_response(const float *gains, double hz, double rate) {
    double db = 0, w = 2 * M_PI * hz / rate;
    for (int i = 0; i < EQ_BANDS; i++) {
        if (gains[i] == 0 || !fits(i, rate)) continue;
        double at = 2 * M_PI * CENTRES[i] / rate;
        Band b = peaking(gains[i], cos(at), sin(at) / (2 * Q));
        double top = pow(b.b0 + b.b1 * cos(w) + b.b2 * cos(2 * w), 2) + pow(b.b1 * sin(w) + b.b2 * sin(2 * w), 2);
        double bottom = pow(1 + b.a1 * cos(w) + b.a2 * cos(2 * w), 2) + pow(b.a1 * sin(w) + b.a2 * sin(2 * w), 2);
        db += 10 * log10(top / bottom);
    }
    return db;
}

void eq_set(const float *gains, float level) {
    for (int i = 0; i < EQ_BANDS; i++) atomic_store_explicit(&wanted[i], gains[i], memory_order_relaxed);
    atomic_store_explicit(&wantedLevel, level, memory_order_relaxed);
}
uint64_t eq_frames(void) { return atomic_load_explicit(&filtered, memory_order_relaxed); }

// MARK: Audio thread

static float toward(float now, float goal, float step) { return fabsf(goal - now) <= step ? goal : now + copysignf(step, goal - now); }

/// Moves the gains by up to `step` dB and returns whether all have arrived.
static bool follow(Filter *f, float step) {
    float goal = atomic_load_explicit(&wantedLevel, memory_order_relaxed);
    f->level = toward(f->level, goal, step);
    bool there = f->level == goal;
    for (int i = 0; i < EQ_BANDS; i++) {
        goal = atomic_load_explicit(&wanted[i], memory_order_relaxed);
        if (f->gains[i] == goal) continue;
        f->gains[i] = toward(f->gains[i], goal, step);
        f->bands[i] = peaking(f->gains[i], f->cosine[i], f->alpha[i]);
        there &= f->gains[i] == goal;
    }
    return there;
}

static void forget(Filter *f) { memset(f->s1, 0, sizeof f->s1); memset(f->s2, 0, sizeof f->s2); }

static void filter(Filter *f, AudioBufferList *list, CMItemCount from, CMItemCount count, const int *active, int bands) {
    double scale = pow(10, f->level / 20);
    int channel = 0;
    for (UInt32 n = 0; n < list->mNumberBuffers; n++) {
        int stride = (int)list->mBuffers[n].mNumberChannels;
        float *data = list->mBuffers[n].mData;
        for (int c = 0; c < stride && channel < CHANNELS; c++, channel++) {
            if (!data) continue;
            double *s1 = f->s1[channel], *s2 = f->s2[channel];
            float *x = data + from * stride + c;
            for (CMItemCount i = 0; i < count; i++, x += stride) {
                double v = *x;
                for (int k = 0; k < bands; k++) {
                    int j = active[k];
                    const Band *b = &f->bands[j];
                    double y = b->b0 * v + s1[j];
                    s1[j] = b->b1 * v - b->a1 * y + s2[j];
                    s2[j] = b->b2 * v - b->a2 * y;
                    v = y;
                }
                *x = (float)(v * scale);
            }
        }
    }
}

static void equalize(Filter *f, AudioBufferList *list, CMItemCount frames) {
    for (CMItemCount at = 0; at < frames;) {
        bool there = follow(f, STEP_DB);
        int active[EQ_BANDS], bands = 0;
        for (int i = 0; i < EQ_BANDS; i++) if (f->gains[i] != 0 && f->usable[i]) active[bands++] = i;
        if (there && bands == 0 && f->level == 0) { forget(f); return; }
        CMItemCount count = there || frames - at < STEP_FRAMES ? frames - at : STEP_FRAMES;
        filter(f, list, at, count, active, bands);
        at += count;
    }
    // Clears what silence leaves behind (slow to compute with) and what a broken sample would spread (NaN).
    for (int c = 0; c < CHANNELS; c++) for (int i = 0; i < EQ_BANDS; i++) {
        if (!(fabs(f->s1[c][i]) > 1e-20 && fabs(f->s1[c][i]) < 1e6)) f->s1[c][i] = 0;
        if (!(fabs(f->s2[c][i]) > 1e-20 && fabs(f->s2[c][i]) < 1e6)) f->s2[c][i] = 0;
    }
    atomic_fetch_add_explicit(&filtered, (uint64_t)frames, memory_order_relaxed);
}

static void process(MTAudioProcessingTapRef tap, CMItemCount frames, MTAudioProcessingTapFlags flags,
                    AudioBufferList *list, CMItemCount *framesOut, MTAudioProcessingTapFlags *flagsOut) {
    Filter *f = MTAudioProcessingTapGetStorage(tap);
    if (MTAudioProcessingTapGetSourceAudio(tap, frames, list, flagsOut, NULL, framesOut) != noErr) { *framesOut = 0; return; }
    // After a seek the old samples have nothing to do with the new ones.
    if (*flagsOut & kMTAudioProcessingTapFlag_StartOfStream) forget(f);
    if (f->channels > 0) equalize(f, list, *framesOut);
}

// MARK: Life of a tap

static void init(MTAudioProcessingTapRef tap, void *info, void **storage) { *storage = calloc(1, sizeof(Filter)); }
static void finalize(MTAudioProcessingTapRef tap) { free(MTAudioProcessingTapGetStorage(tap)); }

static void prepare(MTAudioProcessingTapRef tap, CMItemCount frames, const AudioStreamBasicDescription *format) {
    Filter *f = MTAudioProcessingTapGetStorage(tap);
    forget(f);
    bool floats = format->mFormatID == kAudioFormatLinearPCM && format->mBitsPerChannel == 32
        && (format->mFormatFlags & kAudioFormatFlagIsFloat) && !(format->mFormatFlags & kAudioFormatFlagIsBigEndian);
    f->channels = floats && format->mChannelsPerFrame <= CHANNELS ? (int)format->mChannelsPerFrame : 0;
    for (int i = 0; i < EQ_BANDS; i++) {
        double w = 2 * M_PI * CENTRES[i] / format->mSampleRate;
        f->usable[i] = fits(i, format->mSampleRate);
        f->cosine[i] = cos(w); f->alpha[i] = sin(w) / (2 * Q);
        f->bands[i] = peaking(f->gains[i], f->cosine[i], f->alpha[i]);
    }
    // A song starts with the chosen sound instead of fading into it.
    follow(f, 100);
}

MTAudioProcessingTapRef eq_tap(void) {
    // Assigned one by one: the pointers in this struct are misaligned, and a constant of it does not link.
    MTAudioProcessingTapCallbacks calls;
    memset(&calls, 0, sizeof calls);
    calls.version = kMTAudioProcessingTapCallbacksVersion_0;
    calls.init = init; calls.finalize = finalize; calls.prepare = prepare; calls.process = process;
    MTAudioProcessingTapRef tap = NULL;
    // Before the effects: the bands then keep their place when the song plays at another speed.
    return MTAudioProcessingTapCreate(kCFAllocatorDefault, &calls, kMTAudioProcessingTapCreationFlag_PreEffects, &tap) == noErr ? tap : NULL;
}
