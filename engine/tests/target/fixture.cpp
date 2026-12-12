#include <cstdint>

extern "C" {
std::int32_t fixture_value = 1;
extern const std::uint8_t fixture_marker[] = {0xd1, 0x46, 0xc8, 0xa3, 0x62, 0xfb, 0x1c, 0xe7};

__attribute__((visibility("hidden"))) int fixture_result(const std::int32_t* value) {
    return *value;
}

int fixture_call(const std::int32_t* value) {
    return fixture_result(value);
}
}
