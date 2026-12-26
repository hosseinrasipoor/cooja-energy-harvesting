// SPDX-License-Identifier: MIT
package org.cooja.eh;

import org.contikios.cooja.Mote;
import org.contikios.cooja.Simulation;
import org.contikios.cooja.interfaces.Radio;
import org.contikios.cooja.mspmote.MspMote;
import se.sics.mspsim.core.OperatingModeListener;

/** Integrates CPU/radio power at state transitions, using Cooja microseconds. */
final class ConsumptionTracker {
  private final Simulation simulation;
  private final MspMote mote;
  private final Radio radio;
  private final PluginConfig config;
  private final OperatingModeListener cpuListener;
  private long lastTime;
  private double currentWatts;
  private double energy;

  ConsumptionTracker(Mote candidate, PluginConfig config) {
    if (!(candidate instanceof MspMote msp)) {
      throw new IllegalArgumentException("msp430 consumption requires an MSP430 mote; use constant mode for other mote types");
    }
    this.mote = msp;
    this.config = config;
    simulation = mote.getSimulation();
    radio = mote.getInterfaces().getRadio();
    lastTime = simulation.getSimulationTime();
    currentWatts = power();
    cpuListener = (chip, mode) -> stateChanged();
    mote.getCPU().addOperatingModeListener(cpuListener);
    if (radio != null) { radio.getRadioEventTriggers().addTrigger(this, (event, source) -> stateChanged()); }
  }

  private double power() {
    int mode = Math.clamp(mote.getCPU().getMode(), 0, config.cpuMilliAmps.length - 1);
    double milliAmps = config.cpuMilliAmps[mode];
    if (radio != null && radio.isRadioOn()) {
      milliAmps += radio.isTransmitting() ? config.txMilliAmps : config.listenMilliAmps;
    }
    return milliAmps * config.voltage / 1000;
  }

  private void update(long now) {
    if (now < lastTime) { throw new IllegalStateException("Simulation time went backwards"); }
    energy += currentWatts * (now - lastTime) / 1_000_000.0;
    lastTime = now;
  }

  private void stateChanged() {
    update(simulation.getSimulationTime());
    currentWatts = power();
  }

  double drain(long now) {
    update(now);
    double result = energy;
    energy = 0;
    return result;
  }

  void close() {
    mote.getCPU().removeOperatingModeListener(cpuListener);
    if (radio != null) { radio.getRadioEventTriggers().deleteTriggers(this); }
  }
}
