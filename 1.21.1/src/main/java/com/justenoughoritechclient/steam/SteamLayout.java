package com.justenoughoritechclient.steam;

import com.justenoughoritechclient.network.SteamSnapshot;
import com.justenoughoritechclient.design.BuildableLayout;
import com.justenoughoritechclient.design.SavedLayout;
import com.justenoughoritechclient.sim.ReactorLayout.Placement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;

/** One bank of parallel engines. Every controller owns the three cores above and behind it. */
public record SteamLayout(int engines, int boilers) implements BuildableLayout {
    public static final int BLOCKS_PER_ENGINE = 4;
    public static final String CORE = "oritech:machine_core_1";

    public SteamLayout(int engines) { this(engines, 0); }

    public SteamLayout {
        if (engines < 1 || engines > SteamPlant.MAX_ENGINES || boilers < 0 || boilers > SteamPlant.MAX_BOILERS)
            throw new IllegalArgumentException("Invalid station size");
    }

    public boolean station() { return boilers > 0; }
    private int columns() { return Math.max(1, (int)Math.ceil(Math.sqrt(boilers))); }
    private int rows() { return Math.ceilDiv(boilers, columns()); }
    private int bankWidth() { return 3 * columns() - 1; }
    private int startX() { return (width() - engines) / 2; }
    private int frontZ() { return station() ? length() - 3 : 1; }
    private int bankX() { return (width() - bankWidth()) / 2; }

    @Override public String kind() { return station() ? SavedLayout.STATION : SavedLayout.STEAM; }
    @Override public int width() { return station() ? Math.max(engines,bankWidth()) : engines; }
    @Override public int height() { return station() ? 6 : 2; }
    @Override public int length() { return station() ? 3 * rows() + 5 : 2; }
    @Override public int outerHeight() { return height(); }
    @Override public int outerWidth(Rotation r) { return buildWidth(r); }
    @Override public int outerLength(Rotation r) { return buildLength(r); }
    @Override public int buildWidth(Rotation r) { return r.rotate(Direction.EAST).getAxis() == Direction.Axis.X ? width() : length(); }
    @Override public int buildLength(Rotation r) { return r.rotate(Direction.SOUTH).getAxis() == Direction.Axis.Z ? length() : width(); }

    public Direction facing(Rotation rotation, Mirror mirror) {
        return rotation.rotate(mirror.mirror(Direction.SOUTH));
    }

    public Placement inlet(List<Placement> blocks) {
        return blocks.get((engines / 2 + 1) * BLOCKS_PER_ENGINE - 1);
    }

    @Override
    public BlockPos faceOrigin(BlockPos reference, Direction face, Rotation rotation) {
        return buildOrigin(reference.relative(face), face, rotation);
    }

    @Override
    public BlockPos buildOrigin(BlockPos contact, Direction face, Rotation rotation) {
        int w = buildWidth(rotation), l = buildLength(rotation);
        return contact.offset(
                face == Direction.WEST ? 1 - w : face == Direction.EAST ? 0 : -w / 2,
                face == Direction.DOWN ? 1 - height() : 0,
                face == Direction.NORTH ? 1 - l : face == Direction.SOUTH ? 0 : -l / 2);
    }

    private BlockPos transform(int x, int y, int z, Rotation turn, Mirror mirror) {
        if (mirror == Mirror.FRONT_BACK) x = width() - 1 - x;
        if (mirror == Mirror.LEFT_RIGHT) z = length() - 1 - z;
        return switch (turn) {
            case NONE -> new BlockPos(x,y,z);
            case CLOCKWISE_90 -> new BlockPos(length()-1-z,y,x);
            case CLOCKWISE_180 -> new BlockPos(width()-1-x,y,length()-1-z);
            case COUNTERCLOCKWISE_90 -> new BlockPos(z,y,width()-1-x);
        };
    }

    public BlockPos waterPort(Rotation turn, Mirror mirror) {
        return transform(bankX()+1,0,0,turn,mirror);
    }

    private static Placement block(BlockPos pos, String id, Map<String,String> properties) {
        return new Placement(pos.getX(),pos.getY(),pos.getZ(),id,properties);
    }

    @Override
    public List<Placement> placements(Rotation turn, Mirror mirror) {
        var blocks = new ArrayList<Placement>();
        var front = facing(turn,mirror);
        // Oritech maps local -Z to the left of the controller's facing property.
        var engineState = Map.of("facing",front.getCounterClockWise().getSerializedName());
        int base = station() ? 2 : 0;
        int z = frontZ();
        for (int i=0; i<engines; i++) {
            int x = startX()+i;
            blocks.add(block(transform(x,base,z-1,turn,mirror),CORE,Map.of()));
            blocks.add(block(transform(x,base+1,z-1,turn,mirror),CORE,Map.of()));
            blocks.add(block(transform(x,base+1,z,turn,mirror),CORE,Map.of()));
            blocks.add(block(transform(x,base,z,turn,mirror),SteamSnapshot.ENGINE,engineState));
        }
        if (!station()) return List.copyOf(blocks);

        // Each generator takes a core above and its boiler in the first local +X addon slot.
        var side = turn.rotate(mirror.mirror(Direction.EAST));
        var generatorState = Map.of("facing",side.getOpposite().getSerializedName());
        var boilerState = Map.of("face","wall","facing",side.getSerializedName());
        for (int i=0; i<boilers; i++) {
            int x=bankX()+3*(i%columns()), bz=3*(i/columns());
            blocks.add(block(transform(x,3,bz,turn,mirror),CORE,Map.of()));
            blocks.add(block(transform(x,2,bz,turn,mirror),SteamSnapshot.GENERATOR,generatorState));
            blocks.add(block(transform(x+1,2,bz,turn,mirror),SteamSnapshot.BOILER,boilerState));
        }
        var water = new Circuit();
        var steam = new Circuit();
        int center = startX()+engines/2;
        // Leave a dedicated aisle between generators instead of crossing their upper cores.
        int trunk = columns()==1 ? bankX()+1 : bankX()+3*(columns()/2)-1;
        for (int i=0; i<boilers; i++) {
            int x=bankX()+3*(i%columns())+1, bz=3*(i/columns());
            water.port(x,1,bz,Direction.UP,false);
            water.add(x,0,bz);
            steam.port(x,3,bz,Direction.DOWN,true);
            for (int cx=Math.min(x,center);cx<=Math.max(x,center);cx++) {
                water.add(cx,0,bz+1);
            }
            for (int cx=Math.min(x,trunk);cx<=Math.max(x,trunk);cx++) steam.add(cx,3,bz+1);
        }
        // Separate water and steam headers. The steam riser clears the engine casings.
        for (int depth=1;depth<=z;depth++) water.add(center,0,depth);
        water.port(center,1,z,Direction.UP,true);
        // Oritech pipe blocks automatically attach even to the sides of assembled cores.
        // Leave an air gap around the engines except at the two intended ports.
        for (int depth=1;depth<=z-3;depth++) steam.add(trunk,3,depth);
        for (int x=Math.min(trunk,center);x<=Math.max(trunk,center);x++) steam.add(x,3,z-3);
        steam.add(center,4,z-3);
        for (int depth=z-3;depth<=z+2;depth++) steam.add(center,5,depth);
        for (int y=4;y>=2;y--) steam.add(center,y,z+2);
        steam.port(center,2,z+1,Direction.NORTH,false);
        water.append(blocks,turn,mirror);
        steam.append(blocks,turn,mirror);
        return List.copyOf(blocks);
    }

    private final class Circuit {
        final Set<BlockPos> pipes = new LinkedHashSet<>();
        final Map<BlockPos,Direction> ports = new LinkedHashMap<>();
        final Set<BlockPos> extract = new LinkedHashSet<>();
        void add(int x,int y,int z) { pipes.add(new BlockPos(x,y,z)); }
        void port(int x,int y,int z,Direction side,boolean source) {
            var p = new BlockPos(x,y,z);
            pipes.add(p);
            ports.put(p,side);
            if (source) extract.add(p);
        }

        void append(List<Placement> result, Rotation turn, Mirror mirror) {
            // Trunk first, interfaces last. Reverse demolition detaches endpoints first.
            for (boolean endpoint : new boolean[]{false,true}) for (var p : pipes) {
                if (ports.containsKey(p) != endpoint) continue;
                var state = new LinkedHashMap<String,String>();
                for (var side : Direction.values()) {
                    boolean machine = side == ports.get(p);
                    if (!machine && !pipes.contains(p.relative(side))) continue;
                    var dir = turn.rotate(mirror.mirror(side));
                    state.put(dir.getSerializedName(),machine && extract.contains(p) ? "2" : "1");
                }
                result.add(block(transform(p.getX(),p.getY(),p.getZ(),turn,mirror),
                        endpoint ? SteamSnapshot.CONNECTION : SteamSnapshot.PIPE,state));
            }
        }
    }

    public static String material(String id) {
        return SteamSnapshot.CONNECTION.equals(id) ? SteamSnapshot.PIPE : id;
    }

    @Override public List<Placement> previewPlacements(Rotation r, Mirror m) { return placements(r, m); }
    @Override public List<Placement> layerPlacements(int layer, Rotation r, Mirror m) {
        return placements(r,m).stream().filter(p -> p.y()==layer).toList();
    }
    @Override public Map<String,Integer> blockCounts() {
        var counts = new LinkedHashMap<String,Integer>();
        for (var p : placements(Rotation.NONE,Mirror.NONE)) counts.merge(material(p.blockId()),1,Integer::sum);
        return Map.copyOf(counts);
    }

    @Override public SavedLayout toSavedLayout() {
        var cells = new ArrayList<String>(java.util.Collections.nCopies(width()*length(),""));
        for (var p : placements(Rotation.NONE,Mirror.NONE)) {
            if (p.y() == (station() ? 2 : 0)) cells.set(p.z()*width()+p.x(),p.blockId());
        }
        return new SavedLayout(kind(), width(), length(), height(), 0, cells);
    }
}
