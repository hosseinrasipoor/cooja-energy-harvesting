// SPDX-License-Identifier: MIT
package org.cooja.eh.model;

/** An energy input profile. Times are seconds; returned energy is joules. */
@FunctionalInterface
public interface PowerSource {
  double energyJoules(double startSeconds, double endSeconds);

  static void checkInterval(double start, double end) {
    if (!Double.isFinite(start) || !Double.isFinite(end) || start < 0 || end < start) {
      throw new IllegalArgumentException("Expected a finite interval 0 <= start <= end");
    }
  }

  static double nonnegative(double value, String name) {
    if (!Double.isFinite(value) || value < 0) {
      throw new IllegalArgumentException(name + " must be finite and nonnegative");
    }
    return value;
  }
}
