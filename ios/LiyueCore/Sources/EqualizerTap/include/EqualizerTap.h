#pragma once
#include <AudioToolbox/AudioToolbox.h>
#include <MediaToolbox/MediaToolbox.h>

// The part of the equalizer that runs on the audio thread. It is C because that thread must not
// allocate, lock or wait, which Swift cannot promise, and because Swift has no atomics on iOS 16.

#define EQ_BANDS 10

CF_ASSUME_NONNULL_BEGIN

/// The centre of a band in Hz.
double eq_centre(int band);
/// How much the bands together change a tone of `hz`, in dB.
double eq_response(const float *gains, double hz, double rate);

/// Sets the bands and the overall level, in dB, for every tap, also while it is running.
void eq_set(const float *gains, float level);

/// A tap for one song. It follows `eq_set` and frees itself with the player item.
MTAudioProcessingTapRef _Nullable eq_tap(void) CF_RETURNS_RETAINED;
/// Frames filtered since the app started; lets the tests see that the tap is in use.
uint64_t eq_frames(void);

CF_ASSUME_NONNULL_END
