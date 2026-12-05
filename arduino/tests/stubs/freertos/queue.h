#pragma once
#include "FreeRTOS.h"
#include <deque>
#include <vector>
#include <cstring>
struct TestQueue { size_t capacity, itemSize; std::deque<std::vector<uint8_t>> entries; };
using QueueHandle_t = TestQueue *;
inline QueueHandle_t xQueueCreate(size_t capacity, size_t size) { return new TestQueue{capacity, size, {}}; }
inline BaseType_t xQueueSend(QueueHandle_t queue, const void *item, TickType_t) {
  if (queue->entries.size() >= queue->capacity) return 0;
  const uint8_t *bytes = static_cast<const uint8_t *>(item);
  queue->entries.emplace_back(bytes, bytes + queue->itemSize); return pdTRUE;
}
inline BaseType_t xQueueReceive(QueueHandle_t queue, void *item, TickType_t) {
  if (queue->entries.empty()) return 0;
  memcpy(item, queue->entries.front().data(), queue->itemSize); queue->entries.pop_front(); return pdTRUE;
}
