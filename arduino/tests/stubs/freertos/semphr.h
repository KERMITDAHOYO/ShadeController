#pragma once
#include "FreeRTOS.h"
using SemaphoreHandle_t = void *;
inline SemaphoreHandle_t xSemaphoreCreateRecursiveMutex() { return reinterpret_cast<void *>(1); }
inline BaseType_t xSemaphoreTakeRecursive(SemaphoreHandle_t, TickType_t) { ++testStateLockDepth; return pdTRUE; }
inline void xSemaphoreGiveRecursive(SemaphoreHandle_t) { --testStateLockDepth; }
inline SemaphoreHandle_t xSemaphoreCreateMutex() { return xSemaphoreCreateRecursiveMutex(); }
inline BaseType_t xSemaphoreTake(SemaphoreHandle_t handle, TickType_t time) { return xSemaphoreTakeRecursive(handle, time); }
inline void xSemaphoreGive(SemaphoreHandle_t handle) { xSemaphoreGiveRecursive(handle); }
