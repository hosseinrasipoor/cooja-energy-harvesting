// SPDX-License-Identifier: MIT
package org.cooja.eh;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.Properties;
import java.util.stream.Collectors;
import org.cooja.eh.model.BatteryModel;
import org.cooja.eh.model.ConstantSource;
import org.cooja.eh.model.CsvPowerSource;
import org.cooja.eh.model.PowerSource;
import org.cooja.eh.model.SolarSource;

/** Validated properties; node.N.KEY overrides KEY for a particular mote ID. */
final class PluginConfig {
  private final Properties values = new Properties();
  private final Path directory;
  final long intervalMicros;
  final Set<Integer> mainsNodes;
  final String consumptionMode;
  final double voltage;
  final double txMilliAmps;
  final double listenMilliAmps;
  final double[] cpuMilliAmps;
  final double constantActiveWatts;
  final double constantSleepWatts;
  final Path output;

  PluginConfig(Path path) throws IOException {
    directory = path == null ? Path.of("").toAbsolutePath() : path.toAbsolutePath().getParent();
    if (path != null) {
      try (Reader reader = Files.newBufferedReader(path)) { values.load(reader); }
    }
    double period = number("sample.period_s", 15);
    if (period <= 0 || period > Long.MAX_VALUE / 1_000_000.0) {
      throw new IllegalArgumentException("sample.period_s must be positive and representable");
    }
    intervalMicros = Math.round(period * 1_000_000.0);
    if (intervalMicros < 1) { throw new IllegalArgumentException("Minimum period is one microsecond"); }
    mainsNodes = Arrays.stream(value("mains.nodes", "1").split(","))
        .map(String::strip).filter(s -> !s.isEmpty()).map(Integer::parseInt).collect(Collectors.toUnmodifiableSet());
    consumptionMode = value("consumption.mode", "msp430");
    if (!Set.of("msp430", "constant").contains(consumptionMode)) {
      throw new IllegalArgumentException("consumption.mode must be msp430 or constant");
    }
    voltage = number("voltage_v", 3);
    if (voltage <= 0) { throw new IllegalArgumentException("voltage_v must be positive"); }
    txMilliAmps = number("current.radio_tx_ma", 17.7);
    listenMilliAmps = number("current.radio_listen_ma", 20);
    cpuMilliAmps = Arrays.stream(value("current.cpu_modes_ma", "1.8,0.0545,0.05,0.011,0.0011,0.0002").split(","))
        .map(String::strip).mapToDouble(Double::parseDouble).toArray();
    if (cpuMilliAmps.length == 0) { throw new IllegalArgumentException("CPU current profile is empty"); }
    for (double current : cpuMilliAmps) { PowerSource.nonnegative(current, "CPU current"); }
    constantActiveWatts = number("load.active_mw", 1.2) / 1000;
    constantSleepWatts = number("load.sleep_mw", 0.05) / 1000;
    String outputValue = value("telemetry.csv", "");
    output = outputValue.isEmpty() ? null : directory.resolve(outputValue).normalize();
  }

  private String value(String key, String fallback) { return values.getProperty(key, fallback).strip(); }
  private String nodeValue(int id, String key, String fallback) {
    return value("node." + id + "." + key, value(key, fallback));
  }
  private double number(String key, double fallback) {
    return PowerSource.nonnegative(Double.parseDouble(value(key, Double.toString(fallback))), key);
  }
  private double nodeNumber(int id, String key, double fallback) {
    return PowerSource.nonnegative(Double.parseDouble(nodeValue(id, key, Double.toString(fallback))), key);
  }

  BatteryModel battery(int id) {
    double capacity = nodeNumber(id, "battery.capacity_j", 30);
    if (capacity * 1000 > 0xffff_ffffL) {
      throw new IllegalArgumentException("Battery exceeds the optional uint32 millijoule firmware bridge range");
    }
    return new BatteryModel(capacity, nodeNumber(id, "battery.initial_j", 15),
        nodeNumber(id, "battery.off_j", 3), nodeNumber(id, "battery.on_j", 6));
  }

  PowerSource source(int id) throws IOException {
    return switch (nodeValue(id, "source", "solar")) {
      case "constant" -> new ConstantSource(nodeNumber(id, "constant.power_mw", 1.5) / 1000);
      case "solar" -> new SolarSource(nodeNumber(id, "solar.total_j", 75), nodeNumber(id, "solar.duration_s", 43200));
      case "csv" -> {
        String file = nodeValue(id, "profile.csv", "");
        if (file.isBlank()) { throw new IllegalArgumentException("CSV source requires profile.csv"); }
        yield new CsvPowerSource(directory.resolve(file));
      }
      default -> throw new IllegalArgumentException("source must be constant, solar, or csv");
    };
  }
}
