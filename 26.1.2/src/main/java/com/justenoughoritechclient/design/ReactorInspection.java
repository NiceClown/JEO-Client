package com.justenoughoritechclient.design;

import com.justenoughoritechclient.sim.ReactorDoctor;
import com.justenoughoritechclient.sim.ReactorLayout;
import com.justenoughoritechclient.sim.ReactorParts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static com.justenoughoritechclient.sim.ReactorDoctor.Code.*;
import static com.justenoughoritechclient.sim.ReactorDoctor.Finding;
import static com.justenoughoritechclient.sim.ReactorLayout.*;

/** Inspect the actual shell before reducing the repeated interior to a two-dimensional layout. */
final class ReactorInspection {
    private final Function<BlockPos,String> lookup; // null means that the chunk is unavailable
    private final Map<String,ReactorParts.Part> parts;
    private final int limit;
    private final List<Finding> issues = new ArrayList<>();
    private BlockPos unknown;

    ReactorInspection(Function<BlockPos,String> lookup, int limit, Map<String,ReactorParts.Part> parts) {
        this.lookup = lookup;
        this.limit = Math.min(limit, SavedLayout.LIMIT);
        this.parts = parts;
    }

    private void issue(ReactorDoctor.Code code, BlockPos at, Object... args) {
        if (issues.size()<ReactorDoctor.MAX_FINDINGS) issues.add(new Finding(code,at.immutable(),args));
    }

    private ReactorWorldScanner.Inspection rejected() {
        return new ReactorWorldScanner.Inspection(Optional.empty(),issues);
    }

    // Look along parallel rows so that one broken wall cannot hide the rest of the
    // reactor. Stop at the first complete gap, even if another reactor is nearby.
    private int extent(Direction dir, BlockPos... rows) {
        for (int i=1; i<=limit+2; i++) {
            boolean found=false;
            for (var start : rows) {
                if (ReactorWorldScanner.isShell(lookup.apply(start.relative(dir,i)))) {
                    found=true;
                    break;
                }
            }
            if (!found) return i-1;
        }
        return limit+2;
    }

    ReactorWorldScanner.Inspection inspect(BlockPos controller) {
        if (controller==null || !CONTROLLER.equals(lookup.apply(controller))) {
            issues.add(new Finding(NO_CONTROLLER,null));
            return rejected();
        }
        var rows=new ArrayList<BlockPos>();
        rows.add(controller);
        for (Direction dir : List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
            var neighbor=controller.relative(dir);
            if (ReactorWorldScanner.isShell(lookup.apply(neighbor))) rows.add(neighbor);
        }
        var vertical=rows.toArray(BlockPos[]::new);
        int down=extent(Direction.DOWN,vertical), up=extent(Direction.UP,vertical);
        BlockPos bottom=controller.below(down), top=controller.above(up);
        int west=extent(Direction.WEST,bottom,top), east=extent(Direction.EAST,bottom,top);
        int north=extent(Direction.NORTH,bottom,top), south=extent(Direction.SOUTH,bottom,top);
        int w=west+east-1, h=up+down-1, l=north+south-1;
        if (w<1 || h<1 || l<1 || w>limit || h>limit || l>limit) {
            issue(BOUNDS,controller,limit);
            return rejected();
        }

        var origin=bottom.offset(-west,0,-north);
        var layout=new ReactorLayout();
        layout.resize(w,l,limit);
        layout.setHeight(h,limit);
        int ports=0, rods=0;
        BlockPos freePort=null;
        var pos=new BlockPos.MutableBlockPos();
        for (int z=0; z<=l+1; z++) for (int x=0; x<=w+1; x++) {
            int sides=(x==0 || x==w+1 ? 1 : 0)+(z==0 || z==l+1 ? 1 : 0);
            for (int y=0; y<=h+1; y++) {
                pos.set(origin.getX()+x,origin.getY()+y,origin.getZ()+z);
                String id=read(pos);
                if (unknown!=null) return rejected();
                boolean horizontal=y==0 || y==h+1;
                if (sides+(horizontal ? 1 : 0)>=2) {
                    if (!WALL.equals(id)) issue(EDGE,pos);
                } else if (sides==1) {
                    if (ENERGY_PORT.equals(id)) ports++;
                    else if (CONTROLLER.equals(id)) {
                        if (!controller.equals(pos)) issue(DUPLICATE,pos);
                    } else if (WALL.equals(id)) {
                        if (freePort==null) freePort=pos.immutable();
                    } else if (!ReactorWorldScanner.isShell(id)) issue(SHELL,pos);
                    else if (FUEL_PORT.equals(id) || COOLANT_PORT.equals(id)) issue(MISPLACED,pos);
                } else if (y==0) {
                    if (!WALL.equals(id)) issue(ReactorWorldScanner.isShell(id) ? MISPLACED : SHELL,pos);
                } else if (y==1) {
                    var part=column(pos,h);
                    if (unknown!=null) return rejected();
                    if (part.kind()==ReactorParts.Kind.ROD) rods++;
                    layout.set(x-1,z-1,part);
                    break;
                }
            }
        }
        if (ports==0) issue(NO_PORT,freePort==null ? controller : freePort);
        if (ports>maxEnergyPorts(w,l,h)) issue(PORT_COUNT,controller);
        if (rods==0) issue(NO_RODS,controller);
        if (!issues.isEmpty()) return rejected();
        layout.setEnergyPorts(ports);
        return new ReactorWorldScanner.Inspection(Optional.of(
                new ReactorWorldScanner.ScanResult(layout,origin,controller,ports)),List.of());
    }

    private String read(BlockPos pos) {
        String value=lookup.apply(pos);
        if (value!=null) return value;
        if (unknown==null) {
            unknown=pos.immutable();
            issue(UNLOADED,unknown);
        }
        return "";
    }

    private ReactorParts.Part column(BlockPos.MutableBlockPos cursor,int height) {
        var base=cursor.immutable();
        ReactorParts.Part first=ReactorParts.Part.EMPTY;
        // The first real component gives a useful repair hint even if the bottom is missing.
        for (int y=0; y<height; y++) {
            cursor.set(base.getX(),base.getY()+y,base.getZ());
            String id=read(cursor);
            if (unknown!=null) return first;
            if (id.isEmpty()) {
                if (first!=ReactorParts.Part.EMPTY) issue(COLUMN,cursor,first);
                continue;
            }
            var part=parts.get(id);
            if (part==null) {
                issue(INTERIOR,cursor);
            } else if (first==ReactorParts.Part.EMPTY) {
                first=part;
                for (int offset=0; offset<y; offset++) issue(COLUMN,base.above(offset),first);
            } else if (!first.id().equals(id)) issue(COLUMN,cursor,first);
        }
        var cap=base.above(height);
        String actual=read(cap);
        if (unknown==null) {
            if (first.kind()==ReactorParts.Kind.ROD) {
                if (!FUEL_PORT.equals(actual)) issue(FUEL,cap);
            } else if (first.kind()==ReactorParts.Kind.ABSORBER) {
                if (!COOLANT_PORT.equals(actual)) issue(COOLANT,cap);
            } else if (!WALL.equals(actual)) issue(ReactorWorldScanner.isShell(actual) ? MISPLACED : SHELL,cap);
        }
        return first;
    }
}
