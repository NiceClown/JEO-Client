package com.justenoughoritechclient.sim;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

import static com.justenoughoritechclient.sim.ReactorParts.Kind.*;
import static com.justenoughoritechclient.sim.ReactorParts.Part;

/** Cold-start diagnosis. All changes are trialled on a private copy under the same server settings. */
public final class ReactorDoctor {
    public enum Code {
        NO_CONTROLLER, BOUNDS, UNLOADED, SHELL, EDGE, DUPLICATE, MISPLACED, COLUMN,
        INTERIOR, FUEL, COOLANT, NO_RODS, NO_PORT, PORT_COUNT, OVERHEAT,
        SATURATED, LIMITED, IDLE, UNKNOWN, FAILED
    }

    public record Finding(Code code, BlockPos position, Object... args) {}
    public record Change(BlockPos position, Part before, Part after) {}
    public record Repair(ReactorLayout layout, List<Change> changes, int addedPorts, int peak, long export) {
        public Repair { changes = List.copyOf(changes); }
    }
    public record Report(List<Finding> findings, int peak, long export, Repair repair) {
        public Report { findings = List.copyOf(findings); }
        public static Report structural(List<Finding> findings) { return new Report(findings, -1, 0, null); }
        public boolean alert() { return peak < 0 || findings.stream().anyMatch(f -> f.code == Code.OVERHEAT); }
    }

    public static final int MAX_FINDINGS = 64;
    private static final int[][] DIRECTIONS = {{1,0},{-1,0},{0,1},{0,-1}};
    private final BlockPos origin;
    private final ReactorConfig config;
    private final ReactorInputs.Fuel fuel;
    private final ItemStack coolant;
    private final List<Part> parts;
    private final BooleanSupplier cancelled;
    private long remainingWork = 24_000_000L;
    private int trials;

    public ReactorDoctor(BlockPos origin, ReactorConfig config, ReactorInputs.Fuel fuel, ItemStack coolant,
                         List<Part> parts, BooleanSupplier cancelled) {
        this.origin = origin;
        this.config = config;
        this.fuel = fuel;
        this.coolant = coolant;
        this.parts = List.copyOf(parts);
        this.cancelled = cancelled;
    }

    public Report diagnose(ReactorLayout source) {
        var baseline = simulate(source);
        var hot = new ArrayList<ReactorSimulation.Cell>();
        var idle = new ArrayList<ReactorSimulation.Cell>();
        for (int z=0; z<source.length(); z++) for (int x=0; x<source.width(); x++) {
            var c = baseline.cell(x,z);
            if (c == null) continue;
            if (c.peakHeat > config.maxHeat()) hot.add(c);
            if (baseline.status() == ReactorSimulation.Status.STEADY && !c.didCoolingWork &&
                    (c.part.kind()==VENT || c.part.kind()==ABSORBER || c.part.kind()==PIPE)) idle.add(c);
        }
        hot.sort(Comparator.comparingInt((ReactorSimulation.Cell c) -> c.peakHeat).reversed());
        var findings = new ArrayList<Finding>();
        boolean settled = baseline.status() == ReactorSimulation.Status.STEADY;
        for (var c : hot) {
            if (findings.size() >= MAX_FINDINGS - 2) break;
            findings.add(new Finding(Code.OVERHEAT, at(c), c.peakHeat, config.maxHeat(), c.pulses,
                    Math.max(0,c.pulses - c.part.pulses())));
        }
        if (baseline.status() == ReactorSimulation.Status.RUNNING) findings.add(new Finding(Code.UNKNOWN, null));
        int added = 0;
        if (baseline.generation() > baseline.exportRate()) {
            int free = ReactorLayout.maxEnergyPorts(source.width(),source.length(),source.height()) - source.energyPorts();
            long needed = Math.ceilDiv(baseline.generation(), (long) Math.max(1,config.maxEnergyOutputPerPort())) - source.energyPorts();
            added = (int)Math.min(free, Math.max(0L, needed));
            findings.add(new Finding(added == 0 ? Code.SATURATED : Code.LIMITED, null,
                    baseline.generation()-baseline.exportRate(), added));
        }
        for (var c : idle) {
            if (findings.size() >= MAX_FINDINGS) break;
            findings.add(new Finding(Code.IDLE, at(c), c.part));
        }

        Repair repair = null;
        if (!hot.isEmpty()) repair = cool(source,hot,added);
        else if (settled && (added > 0 || !idle.isEmpty())) {
            var draft = source.copy();
            draft.setEnergyPorts(source.energyPorts()+added);
            var changes = new ArrayList<Change>();
            if (!idle.isEmpty()) {
                var c = idle.getFirst();
                draft.set(c.x,c.z,Part.EMPTY);
                changes.add(new Change(at(c),c.part,Part.EMPTY));
            }
            repair = verify(draft,changes,added);
            if (repair == null && added > 0 && !changes.isEmpty()) {
                draft = source.copy();
                draft.setEnergyPorts(source.energyPorts()+added);
                repair = verify(draft,List.of(),added);
            }
        }
        return new Report(findings,baseline.maxHeatSeen(),baseline.exportRate(),repair);
    }

    private BlockPos at(ReactorSimulation.Cell c) { return origin.offset(c.x+1,1,c.z+1); }

    private Repair cool(ReactorLayout source, List<ReactorSimulation.Cell> hot, int added) {
        var cooling = parts.stream().filter(p -> p.kind()==VENT || p.kind()==ABSORBER)
                .sorted(Comparator.comparingInt(p -> p.kind()==VENT ? 0 : 1)).toList();
        var draft = source.copy();
        draft.setEnergyPorts(source.energyPorts()+added);
        var changes = new ArrayList<Change>();
        // Try every single adjacent addition before accumulating edits. Never remove a rod.
        for (int step=0; step<4 && !cooling.isEmpty(); step++) {
            int bestHeat = Integer.MAX_VALUE;
            Change best = null;
            for (var c : hot.subList(0, Math.min(hot.size(), 6))) {
                for (var part : cooling) for (var d : DIRECTIONS) {
                    int x=c.x+d[0], z=c.z+d[1];
                    if (x<0 || z<0 || x>=draft.width() || z>=draft.length()) continue;
                    var old = draft.get(x,z);
                    if (old.kind()!=EMPTY && old.kind()!=REFLECTOR && old.kind()!=PIPE) continue;
                    if (trials>=48 || remainingWork<=0) return null;
                    draft.set(x,z,part);
                    var change = new Change(origin.offset(x+1,1,z+1),old,part);
                    var candidate = simulate(draft);
                    if (safe(candidate)) {
                        changes.add(change);
                        return new Repair(draft,changes,added,candidate.maxHeatSeen(),candidate.exportRate());
                    }
                    if (candidate.maxHeatSeen()<bestHeat) {
                        bestHeat = candidate.maxHeatSeen();
                        best = change;
                    }
                    draft.set(x,z,old);
                }
            }
            if (best==null) return null;
            changes.add(best);
            var rel = best.position.subtract(origin);
            draft.set(rel.getX()-1,rel.getZ()-1,best.after);
        }
        return null;
    }

    private Repair verify(ReactorLayout layout, List<Change> changes, int added) {
        if (remainingWork <= 0) return null;
        var test = simulate(layout);
        return safe(test) ? new Repair(layout,changes,added,test.maxHeatSeen(),test.exportRate()) : null;
    }

    private boolean safe(ReactorSimulation sim) {
        return sim.status()==ReactorSimulation.Status.STEADY && sim.maxHeatSeen()<=config.maxHeat()
                && sim.exportRate()>0;
    }

    private ReactorSimulation simulate(ReactorLayout layout) {
        if (cancelled.getAsBoolean()) throw new CancellationException();
        trials++;
        var sim = new ReactorSimulation(layout,config,fuel,coolant);
        int cost = Math.max(1,layout.width()*layout.length());
        remainingWork -= cost;
        sim.start();
        do {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            sim.tick();
            remainingWork -= cost;
        } while (sim.status()==ReactorSimulation.Status.RUNNING && remainingWork>0 && sim.ticks()<32_768);
        return sim;
    }
}
