# Third-party notices

## Caliko

Caliko 1.3.8 core library, unmodified official release:
https://github.com/FedUni/caliko/releases/tag/v1.3.8

The MIT license is included at `META-INF/licenses/caliko-LICENSE.txt`.
Source, checksum and acquisition details are recorded in `modules/render-core/libs/README.md`.

## Box3D

The modelling module vendors and links the Box3D rigid-body engine at commit
`336263320469e5e9febfe18697ab562488f7e97a`:

- Upstream: https://github.com/erincatto/box3d
- Vendored sources: `src/main/native/box3d`
- Local JNI bridge: `src/main/native/lattice_box3d_jni.c`
- Vendored source is immutable; see `src/main/native/README.md` for source verification.

Copyright (c) 2026 Erin Catto

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
