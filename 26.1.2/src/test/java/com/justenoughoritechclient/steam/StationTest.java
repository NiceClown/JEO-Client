package com.justenoughoritechclient.steam;

import com.justenoughoritechclient.network.SteamSnapshot;
import com.justenoughoritechclient.design.BlueprintData;
import com.justenoughoritechclient.design.SavedLayout;
import com.justenoughoritechclient.sim.ReactorLayout.Placement;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class StationTest {
    private static SteamPlant plant(boolean legacy) {
        return new SteamPlant(new SteamPlant.Settings(legacy,32,8000,.05f,1,50000,250000,2));
    }
    private static final SteamPlant.Supply STANDARD = new SteamPlant.Supply(128,500,3);

    @Test void reproduceBothInGameBoilerBanksFromTheSameSteamCeiling() {
        for (boolean legacy : new boolean[]{false,true}) {
            var sim=plant(legacy);
            var supply=new SteamPlant.Supply(legacy ? 64 : 128,500,3);
            var p=sim.station(supply,80,0).best();
            assertEquals(legacy ? 7 : 3,p.engines());
            assertEquals(legacy ? 78 : 72,p.steam());
            assertEquals(legacy ? 70 : 64,p.water());
            assertEquals(legacy ? 2251 : 2015,p.output());
            var layout=new SteamLayout(p.engines(),sim.boilers(p,supply));
            assertEquals(legacy ? 13 : 6,layout.boilers());
            var bill=layout.blockCounts();
            assertEquals(legacy ? 138 : 68,bill.get(SteamSnapshot.PIPE));
            assertEquals(legacy ? 205 : 98,bill.values().stream().mapToInt(Integer::intValue).sum());
            assertTrue(sim.station(supply,0,2000).best().output()>=2000);
        }
    }

    @Test void sizesWholeGeneratorsAndHonorsTheReturnLimit() {
        assertEquals(12,STANDARD.rate(plant(false)));
        assertEquals(13,STANDARD.rate(plant(true)));
        for (boolean legacy : new boolean[]{false,true}) {
            var sim = plant(legacy);
            var result = sim.station(STANDARD,80,0).best();
            assertTrue(result.steam() <= 80);
            assertTrue(result.output() > 0);
            assertEquals(6,sim.boilers(result,STANDARD));
            var maximum=sim.station(STANDARD,0,Long.MAX_VALUE).best();
            assertTrue(maximum.water() <= STANDARD.capacity());
            assertTrue(maximum.output() >= result.output());
            var goal=sim.station(STANDARD,0,result.output()).best();
            assertTrue(goal.output() >= result.output());
            assertTrue(goal.steam() <= result.steam());
            assertEquals(0,sim.station(STANDARD,1,0).best().output());
            assertEquals(0,sim.station(SteamPlant.Supply.NONE,80,0).best().output());
            assertEquals(0,new SteamPlant.Supply(128,10,3).rate(sim));
        }
    }

    @Test void completeBlueprintSurvivesStorage() {
        var station = new SteamLayout(7,11);
        var data = new BlueprintData(station.toSavedLayout(),Optional.empty());
        var saved = BlueprintData.CODEC.encodeStart(JsonOps.INSTANCE,data).getOrThrow();
        assertEquals(data,BlueprintData.CODEC.parse(JsonOps.INSTANCE,saved).getOrThrow());
        assertEquals(station,BlueprintData.CODEC.parse(JsonOps.INSTANCE,saved).getOrThrow().layout().resolveSteam());
        var pl=data.layout();
        var corrupt=new ArrayList<>(pl.cells());
        corrupt.set(0,"minecraft:diamond_block");
        assertNull(new SavedLayout(pl.kind(),pl.width(),pl.length(),pl.height(),0,corrupt).resolveSteam());
        assertThrows(IllegalArgumentException.class,()->new SteamLayout(1,SteamPlant.MAX_BOILERS+1));
    }

    @Test void everyBankSizeFitsWithoutOverlappingAnyMachine() {
        for (int b=1;b<=SteamPlant.MAX_BOILERS;b++) {
            var row=new SteamLayout(1+b%41,b);
            var blocks=row.placements(Rotation.NONE,Mirror.NONE);
            assertEquals(blocks.size(),index(row,blocks,Rotation.NONE).size());
            var counts=row.blockCounts();
            assertEquals(b,counts.get(SteamSnapshot.BOILER));
            assertEquals(b,counts.get(SteamSnapshot.GENERATOR));
            assertEquals(b+row.engines()*3,counts.get(SteamLayout.CORE));
            assertFalse(counts.containsKey(SteamSnapshot.CONNECTION));
            assertEquals(row,row.toSavedLayout().resolveSteam());
        }
    }

    private static Map<BlockPos,Placement> index(SteamLayout row,List<Placement> blocks,Rotation rotation) {
        Map<BlockPos,Placement> cells=new HashMap<>();
        for (var p:blocks) {
            assertTrue(p.x()>=0 && p.x()<row.buildWidth(rotation));
            assertTrue(p.z()>=0 && p.z()<row.buildLength(rotation));
            assertTrue(p.y()>=0 && p.y()<row.height());
            assertNull(cells.put(new BlockPos(p.x(),p.y(),p.z()),p),p::toString);
        }
        return cells;
    }

    @Test void afterEveryTransformTwoIsolatedPipeNetworksLinkTheRightPorts() {
        for (int n : new int[]{1,2,3,6,12,41}) for (int b : new int[]{1,2,6,10,16,28})
            for (var turn:Rotation.values()) for (var mirror:Mirror.values()) {
                var row=new SteamLayout(n,b);
                var blocks=row.placements(turn,mirror);
                var cells=index(row,blocks,turn);
                var inlet=row.inlet(blocks);
                var master=new BlockPos(inlet.x(),inlet.y(),inlet.z());
                var pipes=new HashSet<BlockPos>();
                cells.forEach((pos,p)->{if (SteamLayout.material(p.blockId()).equals(SteamSnapshot.PIPE)) pipes.add(pos);});
                var port=row.waterPort(turn,mirror);
                assertTrue(pipes.contains(port));
                assertEquals(0,port.getY());
                var outward=turn.rotate(mirror.mirror(Direction.NORTH));
                assertFalse(cells.containsKey(port.relative(outward)));
                // Oritech can attach to the sides of assembled cores automatically.
                // No pipe except the two central ports should touch the engine bank.
                for (int i=0; i<n*SteamLayout.BLOCKS_PER_ENGINE; i++) {
                    var part=blocks.get(i);
                    var at=new BlockPos(part.x(),part.y(),part.z());
                    for (var side:Direction.values()) if (pipes.contains(at.relative(side))) {
                        assertEquals(master,at);
                        assertTrue(side==Direction.DOWN || side==row.facing(turn,mirror));
                    }
                }
                int circuits=0;
                while (!pipes.isEmpty()) {
                    circuits++;
                    var queue=new ArrayDeque<BlockPos>();
                    var start=pipes.iterator().next();
                    queue.add(start);
                    pipes.remove(start);
                    int boilerSources=0,boilerSinks=0,steam=0,water=0;
                    while (!queue.isEmpty()) {
                        var pos=queue.remove();
                        var p=cells.get(pos);
                        for (var direction : Direction.values()) {
                            var next=pos.relative(direction);
                            var neighbor=cells.get(next);
                            String prop=p.properties().get(direction.getSerializedName());
                            if (neighbor!=null && SteamLayout.material(neighbor.blockId()).equals(SteamSnapshot.PIPE)) {
                                assertEquals("1",prop);
                                if (pipes.remove(next)) queue.add(next);
                            } else if (prop!=null) {
                                assertNotNull(neighbor);
                                assertEquals(SteamSnapshot.CONNECTION,p.blockId());
                                if (neighbor.blockId().equals(SteamSnapshot.BOILER)) {
                                    if (prop.equals("2")) boilerSources++; else boilerSinks++;
                                } else {
                                    assertEquals(master,next);
                                    if (prop.equals("2")) water++; else steam++;
                                }
                            }
                        }
                    }
                    assertTrue(steam==1 && water==0 && boilerSources==b && boilerSinks==0 ||
                            steam==0 && water==1 && boilerSources==0 && boilerSinks==b);
                }
                assertEquals(2,circuits);
            }
    }
}
