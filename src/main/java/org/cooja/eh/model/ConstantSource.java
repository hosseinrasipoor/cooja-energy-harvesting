// SPDX-License-Identifier: MIT
package org.cooja.eh.model;

/** Constant input power, expressed in watts. */
public record ConstantSource(double watts) implements PowerSource {
  public ConstantSource {
    PowerSource.nonnegative(watts, "watts");
  }

  @Override
  public double energyJoules(double start, double end) {
    PowerSource.checkInterval(start, end);
    return watts * (end - start);
  }
}
