// SPDX-License-Identifier: MIT
package org.cooja.eh.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

/** Strict time_s,power_mw input with linear interpolation and zero extrapolation. */
public final class CsvPowerSource implements PowerSource {
  private final double[] times;
  private final double[] watts;

  public CsvPowerSource(Path file) throws IOException {
    var timeList = new ArrayList<Double>();
    var powerList = new ArrayList<Double>();
    boolean header = false;
    int number = 0;
    for (String raw : Files.readAllLines(file)) {
      number++;
      String line = raw.strip();
      if (line.isEmpty() || line.startsWith("#")) {
        continue;
      }
      if (!header) {
        if (!line.replace(" ", "").equals("time_s,power_mw")) {
          throw new IOException("Expected time_s,power_mw header: " + file);
        }
        header = true;
        continue;
      }
      String[] parts = line.split(",", -1);
      if (parts.length != 2) {
        throw new IOException("Expected two columns at line " + number);
      }
      try {
        double t = PowerSource.nonnegative(Double.parseDouble(parts[0].strip()), "time_s");
        double p = PowerSource.nonnegative(Double.parseDouble(parts[1].strip()), "power_mw");
        if (!timeList.isEmpty() && t <= timeList.getLast()) {
          throw new IllegalArgumentException("Times must be strictly increasing");
        }
        timeList.add(t);
        powerList.add(p / 1000.0);
      } catch (IllegalArgumentException ex) {
        throw new IOException("Invalid profile at line " + number + ": " + ex.getMessage(), ex);
      }
    }
    if (timeList.size() < 2) {
      throw new IOException("Power profile must contain at least two samples");
    }
    times = timeList.stream().mapToDouble(Double::doubleValue).toArray();
    watts = powerList.stream().mapToDouble(Double::doubleValue).toArray();
  }

  @Override
  public double energyJoules(double start, double end) {
    PowerSource.checkInterval(start, end);
    double energy = 0;
    for (int i = 0; i + 1 < times.length; i++) {
      double a = Math.max(start, times[i]);
      double b = Math.min(end, times[i + 1]);
      if (b <= a) {
        continue;
      }
      double slope = (watts[i + 1] - watts[i]) / (times[i + 1] - times[i]);
      double pa = watts[i] + slope * (a - times[i]);
      double pb = watts[i] + slope * (b - times[i]);
      energy += (pa + pb) * 0.5 * (b - a);
    }
    return energy;
  }
}
