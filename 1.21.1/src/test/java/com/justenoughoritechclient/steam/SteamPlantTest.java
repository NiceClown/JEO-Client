package com.justenoughoritechclient.steam;

import com.justenoughoritechclient.network.SteamSnapshot;
import net.minecraft.core.RegistryAccess;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SteamPlantTest {
    private static SteamPlant plant(boolean legacy) {
        return new SteamPlant(new SteamPlant.Settings(legacy,32,8000,.05f,1,50000,250000,2));
    }

    @Test void defaultTwoEngineFlowFavorsThreeEngines() {
        for (var legacy:new boolean[]{true,false}) {
            var sim=plant(legacy);
            int flow=legacy?32:80;
            var design=sim.fromSupply(flow);
            assertEquals(flow,sim.fullRate(2));
            assertEquals(3,design.best().engines());
            assertEquals(9,design.best().cores());
            assertEquals(flow,design.best().steam());
            assertTrue(design.best().output()>2*design.row(2).output());
            assertTrue(design.best().output()>design.row(4).output());
            assertEquals(flow,design.best().makeup()+design.best().water());
        }
    }

    @Test void flowMatchesColdStartTicks() {
        for (boolean legacy:new boolean[]{true,false}) {
            var sim=plant(legacy);
            for(int n:new int[]{1,2,3,7,15,41}) {
                int rate=sim.fullRate(n);
                for(int feed:new int[]{rate/3,rate*2/3,rate,rate*2}) {
                    int remaining=0;
                    SteamPlant.Point tick=null;
                    for(int i=0;i<20000;i++) {
                        int fill=Math.min(8000,remaining+feed);
                        tick=sim.tick(n,fill);
                        if (remaining==fill-tick.steam()) break;
                        remaining=fill-tick.steam();
                    }
                    assertEquals(tick,sim.fromSupply(feed).row(n));
                }
            }
        }
    }

    @Test void legacyComputesPowerBeforeRoundingLiquid() {
        var modern=plant(false).tick(1,3300);
        var legacy=plant(true).tick(1,3300);
        assertEquals(16,modern.steam());
        assertEquals(6,legacy.steam());
        assertEquals(14,modern.water());
        assertEquals(5,legacy.water());
        assertEquals((long)(modern.steam()*modern.efficiency()/.05f),modern.generated());
        assertEquals((long)(6.6f*legacy.efficiency()/.05f),legacy.generated());
    }

    @Test void inverseSearchMinimizesFeedAndCanFallBack() {
        var sim=plant(false);
        var answer=sim.forPower(2000).best();
        assertTrue(answer.output()>=2000);
        for (int feed=1;feed<answer.steam();feed++) assertTrue(sim.fromSupply(feed).best().output()<2000);
        var top=sim.forPower(Long.MAX_VALUE);
        assertTrue(top.best().output()>0);
        assertTrue(top.best().output()>sim.tick(41,8000).output());
        for (var row:top.rows()) assertTrue(top.best().output()>=row.output());
    }

    @Test void serverLimitsAndBoilerConversionsAreApplied() {
        var sim=new SteamPlant(new SteamPlant.Settings(false,64,4000,.05f,3,271,4000,1.25));
        var result=sim.fromSupply(80).row(1);
        assertTrue(result.capped());
        assertEquals(271,result.output());
        assertEquals(1280,sim.boilerPower(80));
        assertEquals(80,sim.fullRate(1));
        assertEquals(4000,result.pressure());
    }

    @Test void boilerRoundingUsesTheInstalledConversionRules() {
        assertEquals(800,plant(false).boilerPower(80));
        assertEquals(315,plant(true).boilerPower(32));
        var disabled=new SteamPlant(new SteamPlant.Settings(false,32,8000,.05f,1,4000,4000,0));
        assertEquals(-1,disabled.boilerPower(1));
    }

    @Test void noSteamProducesNothingAndExcessIsNotConsumed() {
        var sim=plant(false);
        assertEquals(0,sim.fromSupply(0).best().output());
        assertEquals(0,sim.tick(1,0).water());
        assertEquals(40,sim.fromSupply(500).row(1).steam());
        assertEquals(41,sim.fromSupply(500).rows().size());
        assertThrows(IllegalArgumentException.class,()->sim.tick(42,4000));
    }

    @Test void missingRecipeOrInvalidCapacityCannotYieldAPlan() {
        for (int amount:new int[]{0,-1,8001})
            assertThrows(IllegalArgumentException.class,
                    ()->new SteamPlant(new SteamPlant.Settings(false,amount,8000,.05f,1,10,10,2)));
    }
}
