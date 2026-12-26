// SPDX-License-Identifier: MIT
#include "contiki.h"
#include "net/ipv6/simple-udp.h"
#include "net/netstack.h"
#include "net/routing/routing.h"
#include "sys/node-id.h"
#include "eh-plugin-bridge.h"
#include <stdio.h>
#include <string.h>

#ifndef EH_PLUGIN_MODE
#define EH_PLUGIN_MODE 1
#endif
volatile uint8_t eh_plugin_mode = EH_PLUGIN_MODE;
volatile uint32_t eh_plugin_battery_mj = 15000;
volatile uint8_t eh_plugin_power_ok = 1;

static struct simple_udp_connection udp;
static uint8_t radio_powered = 1;
static unsigned long sequence;

PROCESS(eh_demo_process, "Energy harvesting bridge demo");
AUTOSTART_PROCESSES(&eh_demo_process);

static void received(struct simple_udp_connection *connection,
    const uip_ipaddr_t *sender, uint16_t sender_port,
    const uip_ipaddr_t *receiver, uint16_t receiver_port,
    const uint8_t *data, uint16_t length)
{
  if(node_id == 1) {
    printf("EH_RX node=%u payload=%.*s\n", node_id, length, (const char *)data);
  }
}

PROCESS_THREAD(eh_demo_process, event, data)
{
  static struct etimer timer;
  static unsigned long last_sent;
  static char payload[40];
  uip_ipaddr_t destination;
  PROCESS_BEGIN();
  simple_udp_register(&udp, 8765, NULL, 8765, received);
  if(node_id == 1) { NETSTACK_ROUTING.root_start(); }
  etimer_set(&timer, CLOCK_SECOND);
  while(1) {
    PROCESS_WAIT_EVENT_UNTIL(etimer_expired(&timer));
    etimer_reset(&timer);
    if(node_id != 1 && eh_plugin_power_ok != radio_powered) {
      radio_powered = eh_plugin_power_ok;
      if(radio_powered) { NETSTACK_MAC.on(); }
      else { NETSTACK_MAC.off(); }
      printf("EH_GATE node=%u time=%lu powered=%u battery_mj=%lu\n",
          node_id, clock_seconds(), radio_powered, (unsigned long)eh_plugin_battery_mj);
    }
    printf("EH_BRIDGE node=%u time=%lu mode=%u powered=%u battery_mj=%lu\n",
        node_id, clock_seconds(), eh_plugin_mode, eh_plugin_power_ok,
        (unsigned long)eh_plugin_battery_mj);
    if(node_id != 1 && eh_plugin_power_ok && clock_seconds() - last_sent >= 5
        && NETSTACK_ROUTING.node_is_reachable()
        && NETSTACK_ROUTING.get_root_ipaddr(&destination)) {
      last_sent = clock_seconds();
      snprintf(payload, sizeof(payload), "%u:%lu", node_id, sequence++);
      simple_udp_sendto(&udp, payload, strlen(payload), &destination);
      printf("EH_TX node=%u payload=%s\n", node_id, payload);
    }
  }
  PROCESS_END();
}
