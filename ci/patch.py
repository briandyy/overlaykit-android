import pathlib
import sys

bridge = pathlib.Path("engine/src/main/cpp/native_bridge.cpp")
source = bridge.read_text()
patched = source

if '#include "platform/live_memory.h"' not in patched:
    anchor = '#include "platform/module.h"'
    if anchor in patched:
        patched = patched.replace(
            anchor, anchor + '\n#include "platform/live_memory.h"', 1
        )

buffer_line = "static engine::BufferMemory memory(encode(100));"
live_line = "static engine::LiveMemory memory;"

if buffer_line in patched:
    patched = patched.replace(buffer_line, live_line, 1)
elif live_line not in patched:
    print("NEITHER BUFFER NOR LIVE BACKEND FOUND")
    print(patched[:4000])
    sys.exit(1)

if patched != source:
    bridge.write_text(patched)
    print("bridge patched")

cmake = pathlib.Path("engine/src/main/cpp/CMakeLists.txt")
cm = cmake.read_text()
if "live_memory.cpp" not in cm:
    if "platform/module.cpp" not in cm:
        print("CMAKE SOURCE ANCHOR NOT FOUND")
        print(cm)
        sys.exit(1)
    cm = cm.replace(
        "platform/module.cpp", "platform/module.cpp platform/live_memory.cpp", 1
    )
    cmake.write_text(cm)
    print("cmake patched")

for line in cm.splitlines():
    if "core_sources" in line:
        print("  >", line)
