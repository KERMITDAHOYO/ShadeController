#pragma once
#include <array>
#include "Arduino.h"
using gpio_num_t = int;
constexpr int ESP_OK = 0, GPIO_MODE_OUTPUT = 1;
inline std::array<int, 64> pinLevels{};
inline int gpio_set_level(gpio_num_t pin, int value) {
  pinLevels.at(pin) = value;
  if (pinLevels.at(D5) && pinLevels.at(D6)) throw std::runtime_error("Both relays commanded");
  return ESP_OK;
}
inline int gpio_set_direction(gpio_num_t, int) { return ESP_OK; }
