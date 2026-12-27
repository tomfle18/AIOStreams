// Adapted for AIOStreams from Nuvio Arc e216dcd (GPL-3.0). See ARC.md.
/*
 * Copyright 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.viren070.aiostreams.exoplayer.compat.avi;

/**
 * A chunk, as defined in the AVI spec.
 *
 * <p>See https://docs.microsoft.com/en-us/windows/win32/directshow/avi-riff-file-reference.
 */
/* package */ interface AviChunk {

  /** Returns the chunk type fourcc. */
  int getType();
}
