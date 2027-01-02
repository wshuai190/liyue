"""Saves self-made songs and videos with yt-dlp the way the apps do, with every kind of sound, picture and cover
that sites have, and looks at what comes out. Usage: check.py <yt-dlp> <folder with ffmpeg and ffprobe>...
Needs a complete ffmpeg of the system to make the songs and to look at the results. Takes half a minute."""
import base64, concurrent.futures, functools, http.server, json, os, subprocess, sys, tempfile, threading

COVER = base64.b64decode("UklGRnwAAABXRUJQVlA4IHAAAADQBACdASpAACQAPu1grE6/pSQiLVzKS/AdiUAZ2/qQG22e6OyPJHBSZVsynRn3oAD+UsIMUs/428zwaC4+rj6+Hs84vv/36D9cF5a6cyWDzOYHIDhKJTkUdwHxfCxaxXrymSYX8nHPg76NWb9EwAAA")
ytdlp, engines = os.path.abspath(sys.argv[1]), [os.path.abspath(a) for a in sys.argv[2:]]
subprocess.run([sys.executable, "-I", ytdlp, "--version"], check=True)
work = tempfile.mkdtemp(); site = os.path.join(work, "site"); os.mkdir(site)


def make(name, *arguments):
    subprocess.run(["ffmpeg", "-v", "error", "-y", *arguments, name], cwd=site, check=True, stderr=subprocess.PIPE)


SOUND = ["-f", "lavfi", "-i", "sine=frequency=440:duration=8:sample_rate=48000"]
PICTURE = ["-f", "lavfi", "-i", "testsrc=duration=8:size=320x180:rate=25"]
open(os.path.join(site, "cover.webp"), "wb").write(COVER)
for kind in "png", "jpg", "gif":
    make("cover." + kind, "-i", "cover.webp")
make("a.m4a", *SOUND, "-c:a", "aac")
make("a.webm", *SOUND, "-c:a", "libopus")
make("a.mp3", *SOUND, "-c:a", "libmp3lame")
make("h264.mp4", *PICTURE, "-c:v", "libx264", "-pix_fmt", "yuv420p")
make("hevc.mp4", *PICTURE, "-c:v", "libx265", "-pix_fmt", "yuv420p", "-tag:v", "hvc1", "-x265-params", "log-level=error")
make("vp9.webm", *PICTURE, "-c:v", "libvpx-vp9", "-b:v", "200k")
make("hdr.webm", *PICTURE, "-c:v", "libvpx-vp9", "-b:v", "200k", "-pix_fmt", "yuv420p10le")
encoders = subprocess.run(["ffmpeg", "-hide_banner", "-encoders"], capture_output=True, text=True).stdout
make("av1.mp4", *PICTURE, "-pix_fmt", "yuv420p", *(["-c:v", "libsvtav1"] if "libsvtav1" in encoders else ["-c:v", "libaom-av1", "-cpu-used", "8", "-strict", "-2"]), "-b:v", "200k")
make("both.mp4", "-i", "h264.mp4", "-i", "a.m4a", "-c", "copy")
make("both.m3u8", "-i", "both.mp4", "-c", "copy", "-hls_time", "3", "-hls_list_size", "0")
make("sound.m3u8", "-i", "a.m4a", "-c", "copy", "-hls_time", "3", "-hls_list_size", "0")


class Quiet(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *_): pass


server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), functools.partial(Quiet, directory=site))
threading.Thread(target=server.serve_forever, daemon=True).start()
base = f"http://127.0.0.1:{server.server_port}/"


def offer(file, sound="none", picture="none"):
    size = {"height": 180, "width": 320, "vbr": 200} if picture != "none" else {"abr": 128}
    return {"format_id": file, "url": base + file, "ext": "mp4" if "m3u8" in file else file.rsplit(".")[-1], "acodec": sound, "vcodec": picture,
            "protocol": "m3u8_native" if "m3u8" in file else "http", "tbr": 200, **size}


m4a, opus = offer("a.m4a", "mp4a.40.2"), offer("a.webm", "opus")
h264, vp9 = offer("h264.mp4", picture="avc1.64001e"), offer("vp9.webm", picture="vp9")
pages = {
    "AAC, Opus, H.264 and VP9": [m4a, opus, vp9, h264], "Opus and VP9": [opus, vp9], "Opus and AV1": [opus, offer("av1.mp4", picture="av01.0.01M.08")],
    "AAC and HEVC": [m4a, offer("hevc.mp4", picture="hvc1.1.6")], "AAC and VP9 in HDR": [m4a, opus, offer("hdr.webm", picture="vp09.02.10.10")],
    "one MP4": [offer("both.mp4", "mp4a.40.2", "avc1.64001e")], "stream": [offer("both.m3u8", "mp4a.40.2", "avc1.64001e")],
    "stream of sound": [offer("sound.m3u8", "mp4a.40.2")], "MP3": [offer("a.mp3", "mp3")],
}
# As in VideoQuality.kt and Downloader.kt.
mp3 = ["-f", "bestaudio/best[height<=480]/best", "-x", "--audio-format", "mp3", "--audio-quality", "320K"]
kinds = {
    "mp3": mp3, "mp3, even loudness": mp3 + ["--postprocessor-args", "ExtractAudio:-af loudnorm=I=-16:TP=-1.5:LRA=11"],
    "m4a": ["-f", "ba[ext=m4a]/ba[acodec^=mp4a]/ba/b[height<=480]/b", "-x", "--audio-format", "m4a"],
    "mp4": ["-f", "bv*[vcodec^=avc1][height<=720]+ba[ext=m4a]/b[ext=mp4][height<=720]/bv*[height<=720]+ba/b", "--merge-output-format", "mp4", "--remux-video", "mp4"],
}
cases = [(k, p, "webp") for k in kinds for p in pages if k != "mp4" or p not in ("stream of sound", "MP3")]
cases += [(k, "AAC, Opus, H.264 and VP9", c) for k in kinds for c in ("jpg", "png", "gif")]


def problems(engine, kind, page, cover):
    folder = tempfile.mkdtemp(dir=work); info = os.path.join(folder, "info.json")
    with open(info, "w") as f:
        json.dump({"id": "x", "title": "Tone", "uploader": "Somebody", "duration": 8, "extractor": "test", "extractor_key": "Test", "webpage_url": base,
                   "_type": "video", "thumbnails": [{"id": "0", "url": base + "cover." + cover}], "formats": pages[page]}, f)
    run = subprocess.run([sys.executable, "-I", ytdlp, "--ignore-config", "--ffmpeg-location", engine, "--load-info-json", info, *kinds[kind],
                          "--embed-thumbnail", "--convert-thumbnails", "jpg", "--add-metadata", "--no-warnings", "-o", folder + "/audio.%(ext)s"],
                         capture_output=True, text=True, cwd=folder)
    if run.returncode: return [run.stderr.strip().splitlines()[-1]]
    file = f"{folder}/audio.{kind[:3]}"
    if not os.path.exists(file): return ["no such file, only " + ", ".join(os.listdir(folder))]
    seen = subprocess.run(["ffprobe", "-v", "error", "-show_streams", "-show_format", "-of", "json", file], capture_output=True, text=True)
    if seen.returncode: return ["cannot be opened: " + seen.stderr.strip()]
    seen = json.loads(seen.stdout); streams = seen["streams"]; covers = sum(s["disposition"]["attached_pic"] for s in streams)
    wrong = []
    if abs(float(seen["format"]["duration"]) - 8) > 0.3: wrong.append("length " + seen["format"]["duration"])
    if sum(s["codec_type"] == "audio" for s in streams) != 1: wrong.append("no sound")
    if covers != 1: wrong.append("no cover")
    if sum(s["codec_type"] == "video" for s in streams) - covers != (kind == "mp4"): wrong.append("picture")
    if seen["format"].get("tags", {}).get("title") != "Tone": wrong.append("no title")
    return wrong


failed = 0
with concurrent.futures.ThreadPoolExecutor(4) as pool:
    for engine in engines:
        results = list(pool.map(lambda c: problems(engine, *c), cases))
        bad = [(c, r) for c, r in zip(cases, results) if r]; failed += len(bad)
        print(f"{engine}: {len(cases) - len(bad)} of {len(cases)} downloads are right")
        for c, r in bad: print("   ", " · ".join(c), "→", "; ".join(r))
sys.exit(bool(failed))
