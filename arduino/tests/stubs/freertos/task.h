#pragma once
#include "FreeRTOS.h"
inline TickType_t xTaskGetTickCount() { return 0; }
inline void vTaskDelayUntil(TickType_t *, TickType_t) {}
inline void vTaskDelay(TickType_t) {}
inline BaseType_t xTaskCreate(void (*)(void *), const char *, uint32_t, void *, int, void *) { return pdPASS; }
inline BaseType_t xTaskCreatePinnedToCore(void (*)(void *), const char *, uint32_t, void *, int, void *, int) { return pdPASS; }
