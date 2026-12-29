package com.justenoughoritechclient.design;

import com.justenoughoritechclient.sim.ReactorDoctor;
import com.justenoughoritechclient.sim.ReactorLayout;
import com.justenoughoritechclient.sim.ReactorParts;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.justenoughoritechclient.sim.ReactorDoctor.Code.*;
import static com.justenoughoritechclient.sim.ReactorLayout.*;
import static org.junit.jupiter.api.Assertions.*;

class ReactorInspectionTest {
    private final ReactorParts.Part rod=new ReactorParts.Part("test:rod","Rod",null,ReactorParts.Kind.ROD,1,1);
    private final ReactorParts.Part absorber=new ReactorParts.Part("test:absorber","Ice",null,ReactorParts.Kind.ABSORBER,0,0);
    private final Map<String,ReactorParts.Part> parts=Map.of(rod.id(),rod,absorber.id(),absorber);
    private final BlockPos origin=new BlockPos(-120,54,110);
    private final Map<BlockPos,String> blocks=new HashMap<>();
    private final ReactorLayout draft=new ReactorLayout();
    private BlockPos controller;

    ReactorInspectionTest() {
        draft.resize(4,3,64);
        draft.set(1,1,rod);
        draft.set(2,1,absorber);
        build(Rotation.NONE,Mirror.NONE);
    }
    private void build(Rotation rot, Mirror mirror) {
        blocks.clear();
        for (var entry : draft.placements(rot,mirror)) {
            var pos=origin.offset(entry.x(),entry.y(),entry.z());
            blocks.put(pos,entry.blockId());
            if (entry.blockId().equals(CONTROLLER)) controller=pos;
        }
    }

    private ReactorWorldScanner.Inspection inspect() {
        return new ReactorInspection(p->blocks.getOrDefault(p,""),64,parts).inspect(controller);
    }
    private void expect(ReactorDoctor.Code code,BlockPos p) {
        var report=inspect();
        assertTrue(report.result().isEmpty());
        assertTrue(report.issues().stream().anyMatch(f->f.code()==code && p.equals(f.position())),report.issues().toString());
        assertTrue(ReactorWorldScanner.scan(k->blocks.getOrDefault(k,""),controller,64,parts).isEmpty());
    }

    @Test void rotationAndMirrorPreserveValidScan() {
        for (Rotation r:Rotation.values()) for (Mirror m:Mirror.values()) {
            build(r,m);
            var ok=inspect();
            assertTrue(ok.issues().isEmpty());
            assertEquals(origin,ok.result().orElseThrow().origin());
            assertEquals(1,ok.result().get().energyPorts());
        }
    }
    @Test void aGapSeparatesNearbyReactorsOnEveryAxis() {
        var original=Map.copyOf(blocks);
        for (var offset:List.of(new BlockPos(7,0,0),new BlockPos(0,6,0),new BlockPos(0,0,6))) {
            original.forEach((pos,id)->blocks.put(pos.offset(offset),id));
        }
        var r=inspect();
        assertTrue(r.issues().isEmpty());
        var scan=r.result().orElseThrow();
        assertEquals(origin,scan.origin());
        assertEquals(draft.width(),scan.layout().width());
        assertEquals(draft.height(),scan.layout().height());
        assertEquals(draft.length(),scan.layout().length());
    }
    @Test void missingPortCannotTurnIntoAnInventedOutput() {
        blocks.replaceAll((p,id)->ENERGY_PORT.equals(id)? WALL:id);
        var r=inspect();
        assertTrue(r.result().isEmpty());
        assertEquals(NO_PORT,r.issues().getFirst().code());
        assertEquals(WALL,blocks.get(r.issues().getFirst().position()));
    }
    @Test void locatesBrokenShellAndSplitColumnEvenDirectlyUnderController() {
        var below=controller.below();
        blocks.remove(below);
        blocks.remove(origin);
        var split=origin.offset(2,2,2);
        blocks.put(split,absorber.id());
        expect(EDGE,below);
        expect(EDGE,origin);
        expect(COLUMN,split);
    }
    @Test void missingBottomDoesNotGetSilentlyFilledIn() {
        var floor=origin.offset(2,1,2);
        blocks.remove(floor);
        expect(COLUMN,floor);
    }
    @Test void checksPortsAgainstTheirActualColumn() {
        var fuel=origin.offset(2,4,2);
        var ice=origin.offset(3,4,2);
        blocks.put(fuel,COOLANT_PORT);
        blocks.put(ice,FUEL_PORT);
        expect(FUEL,fuel);
        expect(COOLANT,ice);
        var wall=origin.offset(5,2,2);
        blocks.put(wall,FUEL_PORT);
        expect(MISPLACED,wall);
    }
    @Test void rejectsAnExtraControllerAndUnknownInterior() {
        var second=origin.offset(5,2,2);
        var foreign=origin.offset(1,1,1);
        blocks.put(second,CONTROLLER);
        blocks.put(foreign,"minecraft:stone");
        expect(DUPLICATE,second);
        expect(INTERIOR,foreign);
    }
    @Test void unavailableChunksAreNotAir() {
        var missing=origin.offset(2,2,2);
        var r=new ReactorInspection(p->p.equals(missing)? null : blocks.getOrDefault(p,""),64,parts).inspect(controller);
        assertTrue(r.result().isEmpty());
        assertEquals(UNLOADED,r.issues().getFirst().code());
        assertEquals(missing,r.issues().getFirst().position());
    }
    @Test void rejectsControllerWithoutWalls() {
        blocks.clear();
        blocks.put(controller,CONTROLLER);
        expect(BOUNDS,controller);
    }
}
