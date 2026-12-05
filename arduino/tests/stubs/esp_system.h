#pragma once
#include <cstdint>
inline uint32_t esp_random() { static uint32_t state = 4400; state ^= state << 13; state ^= state >> 17; state ^= state << 5; return state; }
