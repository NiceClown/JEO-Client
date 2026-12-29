package com.justenoughoritechclient.steam;

import java.util.ArrayList;
import java.util.List;

/**
 * One assembled row with a single feed. A supply is a ceiling, never free steam.
 * Only pressure levels which reproduce their own consumption are recommended.
 */
public final class SteamPlant {
    public static final int MAX_ENGINES = 41; // setupMaster scans 20 positions on either side
    public static final int MAX_BOILERS = 128;
    private static final int MAX_SAMPLES = 2048;

    public record Settings(boolean legacy, int recipeAmount, int tank, float multiplier,
                           int rfPerUnit, long extraction, long storage, double boilerRatio) {
        public boolean usable() {
            return recipeAmount > 0 && tank >= recipeAmount && tank <= 1_000_000
                    && multiplier > 0 && Float.isFinite(multiplier) && rfPerUnit > 0
                    && extraction > 0 && storage > 0 && boilerRatio >= 0 && Double.isFinite(boilerRatio);
        }
    }

    public record Point(int engines, int steam, int water, int pressure, float efficiency, long generated, long output) {
        public int cores() { return engines * 3; }
        public int makeup() { return steam - water; }
        public boolean capped() { return generated > output; }
        public double fill(Settings s) { return 100.0 * pressure / s.tank(); }
    }

    public record Plan(Point best, List<Point> rows) {
        public Plan { rows = List.copyOf(rows); }
        public Point row(int count) { return rows.get(count - 1); }
    }

    private final Settings settings;
    public SteamPlant(Settings settings) {
        if (!settings.usable()) throw new IllegalArgumentException("Invalid steam settings");
        this.settings = settings;
    }

    private float speed(int fill) {
        return ((float) fill / settings.tank()) * (settings.legacy() ? 10f : 25f);
    }

    private float demand(int engines, int fill) {
        return Math.max(1f, settings.recipeAmount() * speed(fill) * engines * settings.multiplier());
    }

    private float efficiency(float speed) {
        if (settings.legacy()) {
            return (float) (0.5f - 0.1966667f * speed
                    + 0.09166666865348816 * Math.pow(speed, 2)
                    - 0.007499999832361937 * Math.pow(speed, 3)) + 0.4f;
        }
        float x = Math.clamp(speed / 25f, 0f, 1f) * 10f;
        return 0.9f + x * (-0.1966667f + x * (0.09166667f - 0.0075f * x));
    }

    /** Values at the start of an active tick, before steam is extracted. */
    public Point tick(int engines, int fill) {
        if (engines < 1 || engines > MAX_ENGINES || fill < 0 || fill > settings.tank())
            throw new IllegalArgumentException("Invalid steam row");
        if (fill < settings.recipeAmount()) return idle(engines);
        float requested = demand(engines, fill);
        int used = Math.min(fill, (int) requested);
        // 1.21.1 uses the float request before rounding. 26.1.2 uses the actual extraction.
        float basis = settings.legacy() ? requested : used;
        int water = Math.max(1, (int)(basis * 0.9f));
        float efficiency = efficiency(speed(fill));
        long generated = (long) (basis * efficiency * settings.rfPerUnit() / settings.multiplier());
        long delivered = Math.min(generated, Math.min(settings.extraction(), settings.storage()));
        return new Point(engines,used,water,fill,efficiency,generated,delivered);
    }

    private static Point idle(int count) { return new Point(count,0,0,0,0,0,0); }

    public int fullRate(int engines) {
        return Math.min(settings.tank(),(int) demand(engines,settings.tank()));
    }

    /** The first pressure at which the integer burn matches this continuous feed. */
    private Point operatingPoint(int engines, int feed) {
        int lo = settings.recipeAmount(), hi = settings.tank();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if ((int)demand(engines,mid) < feed) lo = mid + 1;
            else hi = mid;
        }
        // Oversized recipes/tiny tanks can oscillate or request more steam than is present.
        if ((int)demand(engines,lo) != feed || lo < feed) return idle(engines);
        return tick(engines,lo);
    }

    public Plan fromSupply(int feed) { return plan(Math.max(0,feed),0); }
    public Plan forPower(long target) { return plan(0,Math.max(1,target)); }

    private Plan plan(int feed, long target) {
        var rows = new ArrayList<Point>(MAX_ENGINES);
        Point best = null;
        for (int n=1; n<=MAX_ENGINES; n++) {
            int max = fullRate(n);
            Point point;
            if (target == 0) {
                point = feed == 0 ? idle(n) : operatingPoint(n, Math.min(feed,max));
            } else {
                // Output is not monotonic at high pressure. Do not binary-search RF.
                point = idle(n);
                int steps = Math.min(MAX_SAMPLES,max);
                for (int i=1; i<=steps; i++) {
                    int flow = (int)((long)i*max/steps);
                    Point trial = operatingPoint(n,flow);
                    if (trial.output() > point.output()) point = trial;
                    if (point.output() >= target) break;
                }
            }
            rows.add(point);
            if (best == null || better(point,best,target)) best = point;
        }
        return new Plan(best,rows);
    }

    private static boolean better(Point a, Point b, long target) {
        if (target > 0 && a.output() >= target && b.output() >= target) {
            if (a.steam() != b.steam()) return a.steam() < b.steam();
            return a.engines() < b.engines();
        }
        if (a.output() != b.output()) return a.output() > b.output();
        if (a.steam() != b.steam()) return a.steam() < b.steam();
        return a.engines() < b.engines();
    }

    /** Minimum nominal RF/t for one ideal boiler, including both Oritech conversion steps. */
    public int boilerPower(int steam) {
        if (steam<=0) return 0;
        if (boilerSteam(Integer.MAX_VALUE)<steam) return -1;
        int lo=0, hi=Integer.MAX_VALUE;
        while (lo<hi) {
            int mid=(lo+hi)>>>1;
            if (boilerSteam(mid)<steam) lo=mid+1;
            else hi=mid;
        }
        return lo;
    }

    /** A generator with one boiler is a single indivisible source. Return water uses one extractor. */
    public record Supply(int generatorPower, int pipeAmount, int interval) {
        public static final Supply NONE = new Supply(0,0,0);
        public int capacity() { return interval > 0 ? pipeAmount / interval : 0; }
        public int rate(SteamPlant plant) {
            if (generatorPower <= 0 || interval <= 0) return 0;
            int rate = plant.boilerSteam(generatorPower);
            return rate > 0 && rate <= capacity() && (long) rate * interval <= plant.settings.tank() ? rate : 0;
        }
    }

    public int boilers(Point point, Supply supply) {
        int rate = supply.rate(this);
        return rate <= 0 || point.steam() == 0 ? 0 : Math.ceilDiv(point.steam(), rate);
    }

    /** Whole boilers only. Exhaustion of the shared return line must not stall the master. */
    public Plan station(Supply supply, int feed, long target) {
        int rate = supply.rate(this);
        var rows = new ArrayList<Point>(MAX_ENGINES);
        Point best = null;
        for (int n = 1; n <= MAX_ENGINES; n++) {
            Point choice = idle(n);
            int max = fullRate(n);
            int limit = rate == 0 ? 0 : Math.min(MAX_BOILERS, Math.ceilDiv(max, rate));
            if (target <= 0 && rate > 0) limit = Math.min(limit, feed / rate);
            for (int count = 1; count <= limit; count++) {
                int flow = Math.min(max, count * rate);
                Point trial = operatingPoint(n, flow);
                if (trial.water() > supply.capacity() || (long)trial.water() * supply.interval() > settings.tank())
                    break;
                if (trial.output() > choice.output()) choice = trial;
                if (target > 0 && choice.output() >= target) break;
            }
            rows.add(choice);
            if (best == null || better(choice, best, target)) best = choice;
        }
        return new Plan(best, rows);
    }

    private int boilerSteam(int power) {
        double units=power * settings.boilerRatio();
        float scaled=settings.legacy() ? (float)units : (int)units;
        float amount=scaled * settings.multiplier();
        return settings.legacy() ? Math.round(amount) : (int) amount;
    }
}
