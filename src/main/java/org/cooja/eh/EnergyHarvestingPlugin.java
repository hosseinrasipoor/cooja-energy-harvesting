// SPDX-License-Identifier: MIT
package org.cooja.eh;

import java.awt.BorderLayout;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JInternalFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import org.contikios.cooja.ClassDescription;
import org.contikios.cooja.Cooja;
import org.contikios.cooja.Mote;
import org.contikios.cooja.Plugin;
import org.contikios.cooja.PluginType;
import org.contikios.cooja.Simulation;
import org.contikios.cooja.TimeEvent;
import org.contikios.cooja.VisPlugin;
import org.contikios.cooja.mote.memory.VarMemory;
import org.contikios.cooja.util.EventTriggers;
import org.cooja.eh.model.BatteryModel;
import org.cooja.eh.model.PowerSource;
import org.jdom2.Element;

/** Energy input, storage, and optional firmware power-state bridge for modern Cooja. */
@ClassDescription("Energy harvesting and battery")
@PluginType(PluginType.PType.SIM_PLUGIN)
public final class EnergyHarvestingPlugin implements Plugin {
  private static final System.Logger LOG = System.getLogger(EnergyHarvestingPlugin.class.getName());
  private static final String MODE = "eh_plugin_mode";
  private static final String BATTERY = "eh_plugin_battery_mj";
  private static final String POWER = "eh_plugin_power_ok";
  private final Simulation simulation;
  private final VisPlugin frame;
  private final Map<Mote, Tracker> trackers = new LinkedHashMap<>();
  private final Table tableModel = new Table();
  private volatile List<Row> rows = List.of();
  private Path configFile;
  private PluginConfig config;
  private BufferedWriter writer;
  private TimeEvent tick;
  private long origin;
  private long lastUiUpdate;
  private volatile boolean closed;
  private boolean started;

  private record Row(int id, double stored, boolean powered, double input, double load,
                     double spilled, double unserved, String bridge) {}

  public EnergyHarvestingPlugin(Simulation simulation, Cooja gui) {
    this.simulation = simulation;
    String path = System.getProperty("cooja.eh.config", "");
    if (!path.isBlank()) { configFile = Path.of(path); }
    frame = Cooja.isVisualized() ? new VisPlugin("Energy harvesting and battery", gui, this) : null;
    if (frame != null) {
      frame.setLayout(new BorderLayout());
      frame.add(new JScrollPane(new JTable(tableModel)), BorderLayout.CENTER);
      var controls = new JPanel();
      controls.add(new JLabel("Joules; firmware bridge is optional. Configure before starting."));
      var load = new JButton("Load configuration...");
      load.addActionListener(event -> {
        if (simulation.getSimulationTime() != 0 || simulation.isRunning()) {
          JOptionPane.showMessageDialog(frame, "Reload/reset the simulation before changing the energy model.");
          return;
        }
        var chooser = new JFileChooser();
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
          configFile = chooser.getSelectedFile().toPath();
          if (started) { simulation.invokeSimulationThread(this::initialize); }
        }
      });
      controls.add(load);
      frame.add(controls, BorderLayout.SOUTH);
      frame.setSize(950, 340);
    }
  }

  @Override
  public void startPlugin() {
    closed = false;
    simulation.invokeSimulationThread(() -> {
      initialize();
      simulation.getMoteTriggers().addTrigger(this, (event, mote) -> {
        if (event == EventTriggers.AddRemove.ADD) { add(mote); }
        else { remove(mote); }
      });
      started = true;
    });
  }

  private void initialize() {
    if (tick != null) { tick.remove(); }
    for (Tracker tracker : trackers.values()) { tracker.close(); }
    trackers.clear();
    closeWriter();
    try {
      config = new PluginConfig(configFile);
      origin = simulation.getSimulationTime();
      if (config.output != null) {
        Path parent = config.output.getParent();
        if (parent != null) { Files.createDirectories(parent); }
        // Never silently overwrite an earlier run's telemetry.
        writer = Files.newBufferedWriter(config.output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        writer.write("time_s,node_id,mains,stored_j,powered,harvested_j,requested_j,delivered_j,spilled_j,unserved_j,balance_error_j,bridge\n");
      }
      for (Mote mote : simulation.getMotes()) { add(mote); }
      sample(origin);
      tick = new TimeEvent() {
        @Override public void execute(long time) {
          if (closed) { return; }
          sample(time);
          simulation.scheduleEvent(this, Math.addExact(time, config.intervalMicros));
        }
      };
      simulation.scheduleEvent(tick, Math.addExact(origin, config.intervalMicros));
    } catch (IOException ex) {
      throw new UncheckedIOException("Could not initialize energy harvesting telemetry/profile", ex);
    }
  }

  private void add(Mote mote) {
    try {
      Tracker tracker = new Tracker(mote);
      trackers.put(mote, tracker);
      tracker.publish();
    } catch (IOException ex) {
      throw new UncheckedIOException("Could not load mote power profile", ex);
    }
  }

  private void remove(Mote mote) {
    Tracker tracker = trackers.remove(mote);
    if (tracker != null) { tracker.close(); }
  }

  private void sample(long time) {
    var snapshot = new ArrayList<Row>();
    double seconds = (time - origin) / 1_000_000.0;
    for (Tracker tracker : trackers.values()) {
      tracker.advance(time);
      tracker.publish();
      BatteryModel b = tracker.battery;
      snapshot.add(new Row(tracker.mote.getID(), b.storedJoules(), tracker.powered(),
          b.harvestedJoules(), tracker.mains ? tracker.mainsLoad : b.requestedJoules(),
          b.spilledJoules(), b.unservedJoules(), tracker.bridge));
      if (writer != null) {
        try {
          writer.write(String.format(Locale.ROOT, "%.6f,%d,%s,%.9f,%s,%.9f,%.9f,%.9f,%.9f,%.9f,%.12f,%s%n",
              seconds, tracker.mote.getID(), tracker.mains, b.storedJoules(), tracker.powered(),
              b.harvestedJoules(), tracker.mains ? tracker.mainsLoad : b.requestedJoules(),
              tracker.mains ? tracker.mainsLoad : b.deliveredJoules(), b.spilledJoules(), b.unservedJoules(),
              b.energyBalanceError(), tracker.bridge));
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
      }
    }
    rows = List.copyOf(snapshot);
    if (writer != null) {
      try { writer.flush(); } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }
    if (frame != null && System.nanoTime() - lastUiUpdate > 250_000_000L) {
      lastUiUpdate = System.nanoTime();
      SwingUtilities.invokeLater(tableModel::fireTableDataChanged);
    }
  }

  private final class Tracker {
    final Mote mote;
    final BatteryModel battery;
    final PowerSource source;
    final boolean mains;
    final ConsumptionTracker consumption;
    final VarMemory memory;
    long lastTime;
    double mainsLoad;
    String bridge = "monitor-only";

    Tracker(Mote mote) throws IOException {
      this.mote = mote;
      battery = config.battery(mote.getID());
      source = config.source(mote.getID());
      mains = config.mainsNodes.contains(mote.getID());
      consumption = config.consumptionMode.equals("msp430") ? new ConsumptionTracker(mote, config) : null;
      memory = new VarMemory(mote.getMemory());
      lastTime = simulation.getSimulationTime();
    }

    boolean powered() { return mains || battery.isPowered(); }

    void advance(long time) {
      double elapsed = (time - lastTime) / 1_000_000.0;
      double load = consumption == null
          ? (powered() ? config.constantActiveWatts : config.constantSleepWatts) * elapsed
          : consumption.drain(time);
      if (mains) { mainsLoad += load; }
      else {
        battery.advance(source.energyJoules((lastTime - origin) / 1_000_000.0, (time - origin) / 1_000_000.0), load);
      }
      lastTime = time;
    }

    void publish() {
      if (!memory.variableExists(MODE)) { bridge = "monitor-only"; return; }
      if (memory.getByteValueOf(MODE) != 1) { bridge = "firmware-owned"; return; }
      if (!memory.variableExists(BATTERY) || !memory.variableExists(POWER)
          || memory.getVariableSize(BATTERY) != 4 || memory.getVariableSize(POWER) != 1) {
        bridge = "invalid-bridge";
        return;
      }
      memory.setInt32ValueOf(BATTERY, (int) Math.round((mains ? battery.capacityJoules() : battery.storedJoules()) * 1000));
      memory.setByteValueOf(POWER, (byte) (powered() ? 1 : 0));
      bridge = "firmware-gated";
    }

    void close() { if (consumption != null) { consumption.close(); } }
  }

  private void closeWriter() {
    if (writer != null) {
      try { writer.close(); } catch (IOException ex) { LOG.log(System.Logger.Level.WARNING, "Closing telemetry failed", ex); }
      writer = null;
    }
  }

  @Override
  public void closePlugin() {
    closed = true;
    Runnable cleanup = () -> {
      if (tick != null) { tick.remove(); }
      simulation.getMoteTriggers().deleteTriggers(this);
      for (Tracker tracker : trackers.values()) { tracker.close(); }
      trackers.clear();
      closeWriter();
    };
    if (simulation.isSimulationThread()) { cleanup.run(); }
    else { simulation.invokeSimulationThread(cleanup); }
  }

  @Override public JInternalFrame getCooja() { return frame; }

  @Override public Collection<Element> getConfigXML() {
    return configFile == null ? List.of() : List.of(new Element("config_file").setText(configFile.toString()));
  }

  @Override public boolean setConfigXML(Collection<Element> elements, boolean visualized) {
    for (Element element : elements) {
      if (element.getName().equals("config_file")) { configFile = Path.of(element.getTextTrim()); }
    }
    return true;
  }

  private final class Table extends AbstractTableModel {
    private static final String[] NAMES = {"Mote", "Stored J", "Powered", "Input J", "Requested J", "Spilled J", "Unserved J", "Bridge"};
    @Override public int getRowCount() { return rows.size(); }
    @Override public int getColumnCount() { return NAMES.length; }
    @Override public String getColumnName(int column) { return NAMES[column]; }
    @Override public Object getValueAt(int index, int column) {
      List<Row> snapshot = rows;
      if (index >= snapshot.size()) { return ""; }
      Row r = snapshot.get(index);
      return switch (column) {
        case 0 -> r.id(); case 1 -> r.stored(); case 2 -> r.powered(); case 3 -> r.input();
        case 4 -> r.load(); case 5 -> r.spilled(); case 6 -> r.unserved(); case 7 -> r.bridge();
        default -> "";
      };
    }
  }
}
