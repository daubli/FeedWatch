# FFmpeg for NDI® HX

libndi decodes NDI® HX through FFmpeg, which it loads at runtime. `build-android.sh` builds the two libraries it
needs from an FFmpeg 7.1.x source tarball, with only FFmpeg's MediaCodec wrappers, so the device's own decoders do
the decoding. See the script for how to run it.

## License

FFmpeg is licensed under the GNU Lesser General Public License version 2.1 or later; the build uses no GPL or
nonfree parts. The patches in this folder, `mediacodec-aac.patch` and `zero-extradata.patch`, are changes to FFmpeg
and are licensed under the same terms, not under the Apache License 2.0 of the rest of this repository. The app
shows the FFmpeg license under About › Third-party licenses when it carries these libraries.

FFmpeg source code: https://ffmpeg.org/releases/
