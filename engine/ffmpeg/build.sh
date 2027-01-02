#!/bin/bash
# Builds the small FFmpeg that Liyue ships: decoding what the apps play, MP3, and putting files
# into MP4. LGPL, no GPL or non-free parts. Usage: build.sh <target> <output folder>
# Targets: macos-arm64 macos-x64 linux-x64 windows-x64 android-arm64 android-x64
set -euo pipefail
target=$1
mkdir -p "$2"; out=$(cd "$2" && pwd)
here=$(cd "$(dirname "$0")" && pwd)
work=${WORK:-$here/build}/$target
ffmpeg=8.1.4; ffmpeg_sha=8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac
lame=3.100;   lame_sha=ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e
jobs=$( (nproc || sysctl -n hw.ncpu) 2>/dev/null)
mkdir -p "$work"; cd "$work"

fetch() { # url sha file
  [ -f "$3" ] || curl -fsSL -o "$3" "$1"
  echo "$2  $3" | (sha256sum -c - 2>/dev/null || shasum -a 256 -c -)
}
fetch "https://ffmpeg.org/releases/ffmpeg-$ffmpeg.tar.xz" $ffmpeg_sha ../ffmpeg.tar.xz
fetch "https://downloads.sourceforge.net/project/lame/lame/$lame/lame-$lame.tar.gz" $lame_sha ../lame.tar.gz
rm -rf lame-$lame ffmpeg-$ffmpeg; tar xf ../lame.tar.gz; tar xf ../ffmpeg.tar.xz
# LAME's own copy is too old to know these systems.
cp -f /usr/share/misc/config.sub lame-$lame/ 2>/dev/null || curl -fsSL -o lame-$lame/config.sub "https://raw.githubusercontent.com/gcc-mirror/gcc/releases/gcc-14/config.sub"

cc=cc; cflags="-Os -fPIC"; ldflags=""; host=""; opts=(); strip=strip
case $target in
  macos-*)
    arch=${target#macos-}; [ $arch = x64 ] && arch=x86_64
    cc=clang; cflags="$cflags -arch $arch -mmacosx-version-min=11.0"; ldflags="-arch $arch -mmacosx-version-min=11.0"; host="--host=${arch/arm64/aarch64}-apple-darwin"
    opts=(--arch=$arch --target-os=darwin --enable-cross-compile --cc="clang -arch $arch" --install-name-dir=@loader_path --enable-securetransport); strip="strip -x" ;;
  linux-x64)
    opts=(--enable-openssl --enable-version3 --extra-ldexeflags=-Wl,-rpath,OWN_FOLDER --extra-ldsoflags=-Wl,-rpath,OWN_FOLDER) ;;
  windows-x64)
    cc=x86_64-w64-mingw32-gcc; host=--host=x86_64-w64-mingw32; strip=x86_64-w64-mingw32-strip; ldflags="-static-libgcc -static"
    opts=(--arch=x86_64 --target-os=mingw32 --cross-prefix=x86_64-w64-mingw32- --enable-schannel --disable-pthreads --enable-w32threads) ;;
  android-*)
    abi=aarch64; [ $target = android-x64 ] && abi=x86_64
    bin=$(echo "${ANDROID_NDK_HOME:?}"/toolchains/llvm/prebuilt/*/bin); cc=$bin/$abi-linux-android26-clang; host=--host=$abi-linux-android; strip=$bin/llvm-strip
    ldflags="-Wl,-z,max-page-size=16384"
    opts=(--arch=$abi --target-os=android --enable-cross-compile --cc=$cc --cxx=$cc++ --ar=$bin/llvm-ar --nm=$bin/llvm-nm --ranlib=$bin/llvm-ranlib --strip=$strip
      --extra-ldexeflags=-Wl,-rpath,OWN_FOLDER) ;;
esac

export PATH; prefix=$work/prefix; rm -rf "$prefix"
if [ -n "${bin:-}" ]; then export AR=$bin/llvm-ar RANLIB=$bin/llvm-ranlib; fi
(cd lame-$lame
  sed -i.bak '/lame_init_old/d' include/libmp3lame.sym
  CC="$cc" CFLAGS="$cflags" LDFLAGS="$ldflags" ./configure $host --prefix="$prefix" --disable-shared --enable-static --disable-frontend --disable-decoder --disable-gtktest >configure.log 2>&1 || { tail -30 configure.log; exit 1; }
  make -j"$jobs" >make.log 2>&1 || { tail -30 make.log; exit 1; }
  make install >/dev/null 2>&1)

protocols=file,pipe,data,crypto,http,tcp,hls,concat
decoders=aac,aac_latm,mp3float,mp3,opus,vorbis,flac,alac,ac3,eac3,wmav2,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be,pcm_s32le,pcm_f32le,pcm_u8,mjpeg,png,webp,vp8,vp9,bmp,gif
filters=aresample,aformat,anull,atempo,loudnorm,volume,atrim,asetpts,scale,format,null,fps,crop,copy,trim,setpts,transpose,hflip,vflip
case ${PARTS:-$target} in   # PARTS: another system's selection, to try it out here
  # The app plays with Android's own decoders and yt-dlp does the downloading. VP9 is there for all: without
  # its decoder FFmpeg does not know what it puts into an MP4, and the file cannot be opened.
  android-*) ;;
  *) protocols=$protocols,https,tls,udp; decoders=$decoders,h264,hevc,mpeg4 ;;
esac
cd ffmpeg-$ffmpeg
./configure --prefix="$prefix" "${opts[@]}" \
  --enable-shared --disable-static --enable-small --disable-debug --disable-doc --disable-autodetect --disable-everything \
  --disable-ffplay --disable-avdevice --enable-zlib --enable-libmp3lame \
  --extra-cflags="$cflags -I$prefix/include" --extra-ldflags="$ldflags -L$prefix/lib" --pkg-config-flags=--static \
  --enable-protocol=$protocols --enable-decoder=$decoders --enable-filter=$filters \
  --enable-encoder=libmp3lame,aac,pcm_s16le,mjpeg,png,rawvideo \
  --enable-demuxer=gif,mov,matroska,mp3,aac,flac,ogg,wav,aiff,ac3,eac3,asf,flv,hls,mpegts,concat,ffmetadata,image2,image2pipe,image_jpeg_pipe,image_png_pipe,image_webp_pipe,pcm_s16le \
  --enable-muxer=mp3,mp4,mov,ipod,matroska,matroska_audio,webm,ogg,opus,adts,flac,wav,pcm_s16le,rawvideo,image2,image2pipe,mjpeg,ffmetadata,null,mpegts \
  --enable-parser=aac,aac_latm,ac3,av1,flac,gif,h264,hevc,mjpeg,mpeg4video,mpegaudio,opus,png,vorbis,vp8,vp9,webp \
  --enable-bsf=aac_adtstoasc,av1_frame_merge,extract_extradata,h264_mp4toannexb,hevc_mp4toannexb,mjpeg2jpeg,null,opus_metadata,setts,vp9_superframe,vp9_superframe_split \
  >configure.log 2>&1 || { tail -40 configure.log; tail -40 ffbuild/config.log; exit 1; }
# The programs look for their libraries next to themselves. Written here, because configure, make and
# the shell would each replace the $ of $ORIGIN.
perl -pi -e "s/OWN_FOLDER/'\\\$\\\$ORIGIN'/g" ffbuild/config.mak
make -j"$jobs" >make.log 2>&1 || { grep -iE "error|undefined" make.log | head -30; exit 1; }
make install >/dev/null 2>&1

rm -rf "$out/$target"; mkdir -p "$out/$target"
case $target in
  windows-x64) cp "$prefix"/bin/*.exe "$prefix"/bin/*.dll "$out/$target/" ;;
  # The names Android unpacks are lib*.so, programs included.
  android-*) cp "$prefix"/bin/ffmpeg "$out/$target/libffmpeg.so"; cp "$prefix"/bin/ffprobe "$out/$target/libffprobe.so"; cp -L "$prefix"/lib/*.so "$out/$target/" ;;
  *) cp "$prefix"/bin/ffmpeg "$prefix"/bin/ffprobe "$out/$target/"
     # One file per library, under the name the programs ask for.
     for l in avcodec avfilter avformat avutil swresample swscale; do f=$(ls "$prefix"/lib | grep -E "^lib$l(\.so)?\.[0-9]+(\.dylib)?$" | head -1); cp -L "$prefix/lib/$f" "$out/$target/"; done ;;
esac
for f in "$out/$target"/*; do $strip "$f"; done
if [[ $target = macos-* ]]; then for f in "$out/$target"/*; do codesign -f -s - "$f" 2>/dev/null; done; fi
cp COPYING.LGPLv2.1 COPYING.LGPLv3 "$out/$target/"; cp ../lame-$lame/COPYING "$out/$target/COPYING.LAME"
du -sk "$out/$target"
