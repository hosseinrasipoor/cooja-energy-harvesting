// SPDX-License-Identifier: MIT
package org.cooja.eh.model;

/**
 * A synthetic parabolic solar-power profile, not a calibrated solar-panel model.
 * Cumulative input over a day is totalJoules * (3*x*x - 2*x*x*x), x=t/duration.
 * The exact integral makes harvested input independent of the sampling interval.
 */
public record SolarSource(double totalJoules, double durationSeconds) implements PowerSource {
  public SolarSource {
    PowerSource.nonnegative(totalJoules, "totalJoules");
    if (!Double.isFinite(durationSeconds) || durationSeconds <= 0) {
      throw new IllegalArgumentException("durationSeconds must be finite and positive");
    }
  }

  private double cumulative(double seconds) {
    double x = Math.clamp(seconds / durationSeconds, 0.0, 1.0);
    return totalJoules * x * x * (3.0 - 2.0 * x);
  }

  @Override
  public double energyJoules(double start, double end) {
    PowerSource.checkInterval(start, end);
    return cumulative(end) - cumulative(start);
  }
}
