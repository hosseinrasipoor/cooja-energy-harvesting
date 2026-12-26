// SPDX-License-Identifier: MIT
package org.cooja.eh.model;

/**
 * Interval energy budget with bounded storage and depletion/recovery hysteresis.
 * Incoming energy and requested load are aggregated over an interval. This is
 * not a voltage, charge-chemistry, cold-start, converter, or thermal model.
 */
public final class BatteryModel {
  private final double initial;
  private final double capacity;
  private final double offThreshold;
  private final double onThreshold;
  private double stored;
  private double harvested;
  private double requested;
  private double delivered;
  private double spilled;
  private double unserved;
  private boolean powered;

  public BatteryModel(double capacity, double initial, double off, double on) {
    PowerSource.nonnegative(capacity, "capacity");
    PowerSource.nonnegative(initial, "initial");
    PowerSource.nonnegative(off, "off threshold");
    PowerSource.nonnegative(on, "on threshold");
    if (capacity <= 0 || initial > capacity || off >= on || on > capacity) {
      throw new IllegalArgumentException("Require 0 <= off < on <= capacity and initial <= capacity");
    }
    this.initial = initial;
    this.capacity = capacity;
    this.offThreshold = off;
    this.onThreshold = on;
    stored = initial;
    powered = initial >= on;
  }

  public void advance(double inputJoules, double requestedJoules) {
    PowerSource.nonnegative(inputJoules, "inputJoules");
    PowerSource.nonnegative(requestedJoules, "requestedJoules");
    double available = stored + inputJoules;
    double supplied = Math.min(available, requestedJoules);
    double remainder = available - supplied;
    spilled += Math.max(0, remainder - capacity);
    stored = Math.min(capacity, remainder);
    harvested += inputJoules;
    requested += requestedJoules;
    delivered += supplied;
    unserved += requestedJoules - supplied;
    if (powered && stored < offThreshold) {
      powered = false;
    } else if (!powered && stored >= onThreshold) {
      powered = true;
    }
  }

  public double storedJoules() { return stored; }
  public double capacityJoules() { return capacity; }
  public double harvestedJoules() { return harvested; }
  public double requestedJoules() { return requested; }
  public double deliveredJoules() { return delivered; }
  public double spilledJoules() { return spilled; }
  public double unservedJoules() { return unserved; }
  public boolean isPowered() { return powered; }
  public double energyBalanceError() { return initial + harvested - stored - delivered - spilled; }
}
