#pragma once
#include <cstdint>
using TickType_t = uint32_t;
using BaseType_t = int;
const BaseType_t pdTRUE = 1, pdPASS = 1;
const TickType_t portMAX_DELAY = 0xffffffff;
#define pdMS_TO_TICKS(value) (value)
inline int testStateLockDepth = 0;
