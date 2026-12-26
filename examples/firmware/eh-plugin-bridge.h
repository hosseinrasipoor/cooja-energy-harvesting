// SPDX-License-Identifier: MIT
#ifndef COOJA_EH_PLUGIN_BRIDGE_H
#define COOJA_EH_PLUGIN_BRIDGE_H
#include <stdint.h>

/* Fixed widths are required: MSP430 int is 16 bits. Keep the symbols in the ELF. */
extern volatile uint8_t eh_plugin_mode;       /* 1: plugin owns energy, 0: firmware owns it */
extern volatile uint32_t eh_plugin_battery_mj;
extern volatile uint8_t eh_plugin_power_ok;
#endif
