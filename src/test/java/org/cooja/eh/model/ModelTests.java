// SPDX-License-Identifier: MIT
package org.cooja.eh.model;

import java.nio.file.Files;
import java.nio.file.Path;

/** Dependency-free executable tests: run with the Gradle modelTest task. */
public final class ModelTests {
  private static int checks;

  private static void near(double expected, double actual) {
    checks++;
    if (!Double.isFinite(actual) || Math.abs(expected - actual) > 1e-8 * Math.max(1, Math.abs(expected))) {
      throw new AssertionError("Expected " + expected + ", got " + actual);
    }
  }

  private static void truth(boolean value) {
    checks++;
    if (!value) { throw new AssertionError("Condition failed"); }
  }

  private static void invalid(Runnable task) {
    checks++;
    try { task.run(); } catch (IllegalArgumentException expected) { return; }
    throw new AssertionError("Invalid input was accepted");
  }

  public static void main(String[] args) throws Exception {
    var constant = new ConstantSource(0.002);
    near(0.02, constant.energyJoules(5, 15));
    var solar = new SolarSource(75, 43200);
    near(75, solar.energyJoules(0, 43200));
    near(37.5, solar.energyJoules(0, 21600));
    near(0, solar.energyJoules(43200, 86400));
    for (int step : new int[]{1, 15, 60, 137}) {
      double energy = 0;
      for (int t = 0; t < 43200; t += step) {
        energy += solar.energyJoules(t, Math.min(t + step, 43200));
      }
      near(75, energy);
    }

    var battery = new BatteryModel(30, 15, 3, 6);
    truth(battery.isPowered());
    battery.advance(0, 13);
    near(2, battery.storedJoules());
    truth(!battery.isPowered());
    battery.advance(3, 0);
    truth(!battery.isPowered());
    battery.advance(1, 0);
    truth(battery.isPowered());
    battery.advance(100, 0);
    near(30, battery.storedJoules());
    near(76, battery.spilledJoules());
    battery.advance(0, 40);
    near(0, battery.storedJoules());
    near(10, battery.unservedJoules());
    near(43, battery.deliveredJoules());
    near(0, battery.energyBalanceError());

    var simultaneous = new BatteryModel(10, 10, 1, 2);
    simultaneous.advance(5, 5);
    near(10, simultaneous.storedJoules());
    near(0, simultaneous.spilledJoules());
    for (int i = 0; i < 1000; i++) {
      simultaneous.advance((i % 7) * 0.03, (i % 11) * 0.02);
      truth(simultaneous.storedJoules() >= 0 && simultaneous.storedJoules() <= 10);
      near(0, simultaneous.energyBalanceError());
    }

    Path profile = Files.createTempFile("cooja-eh-model", ".csv");
    try {
      Files.writeString(profile, "time_s,power_mw\n0,0\n10,2\n20,0\n");
      var measured = new CsvPowerSource(profile);
      near(0.02, measured.energyJoules(0, 20));
      near(0.015, measured.energyJoules(5, 15));
      near(0, measured.energyJoules(20, 100));
      Files.writeString(profile, "time_s,power_mw\n0,1\n0,2\n");
      checks++;
      try { new CsvPowerSource(profile); throw new AssertionError("Duplicate times accepted"); }
      catch (java.io.IOException expected) { /* expected */ }
    } finally { Files.deleteIfExists(profile); }

    invalid(() -> new ConstantSource(-1));
    invalid(() -> new SolarSource(1, 0));
    invalid(() -> new SolarSource(Double.NaN, 10));
    invalid(() -> constant.energyJoules(2, 1));
    invalid(() -> new BatteryModel(1, 2, 0.1, 0.2));
    invalid(() -> new BatteryModel(1, 0.5, 0.5, 0.5));
    invalid(() -> battery.advance(Double.NaN, 0));
    System.out.println("Energy model checks passed: " + checks);
  }
}
