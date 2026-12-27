# Format compatibility

The compat sources are adapted from [NuvioTV-Fork](https://github.com/ysosrs123/NuvioTV-Fork/tree/e216dcd2f30cd4832ef4e10c3d34b2be364f1e44/app/src/main/java/com/nuvio/tv/core/player)
under GPLv3. The AVI Java sources retain their AndroidX Apache 2.0 notices.
The renderer integrates the timestamp repair from DecodeOrderPtsVideoRenderer.
The AIOStreams extractor, renderer factory and Dolby Vision routing remain the integration points.

The native RPU guard comes from [Arc's C++ check](https://github.com/ysosrs123/NuvioTV-Fork/blob/e216dcd2f30cd4832ef4e10c3d34b2be364f1e44/app/src/main/cpp/dovi_rpu_guard.h).
It runs before libdovi converts a new RPU. The Kotlin reader also extracts source
luminance and level 6 metadata for HDR10 fallback. Static metadata is inserted
on keyframes only when absent. An unlabelled HEVC track is probed on its first
clear Annex B sample. HDR10+ filtering requires an HDR10 display that does
not report HDR10+ and a matching message in the probed sample.

## Testing

The compat tests and Dolby Vision fixtures are based on the same Arc revision.
FormatTrackTest checks the AIOStreams track boundary, including TS read-ahead.
Test on Android with Media3 1.11.1 and JUnit 4.13.2. The tests exercise parsers
and format handling. Check hardware decoding, output mode and audio sync
separately on a TV.

## Packaging

The dev build of Android Check uploads an unsigned armeabi-v7a release.
Sign it locally with the same private key for each update. The installable
package is io.github.tomfle18.aiostreams.arc. A debug build adds .debug.
