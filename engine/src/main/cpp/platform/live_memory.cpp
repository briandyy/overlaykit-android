#include "core/memory.h"

// LiveMemory is still a forward declaration in core/memory.h. This unit exists
// so the shared source list in CMakeLists.txt stays identical for the host
// tests and the Android build; it will hold the process read/write backend once
// the class is defined.
