package com.justenoughoritechclient.sim;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CancellationException;

import static com.justenoughoritechclient.sim.ReactorDoctor.Code.*;
import static com.justenoughoritechclient.sim.ReactorParts.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class ReactorDoctorTest {
    private final ReactorParts.Part rod=new ReactorParts.Part("test:rod","Rod",null,ROD,1,1);
    private final ReactorParts.Part vent=new ReactorParts.Part("test:vent","Vent",null,VENT,0,0);
    private final ReactorParts.Part absorber=new ReactorParts.Part("test:ice","Ice",null,ABSORBER,0,0);
    private final BlockPos origin=new BlockPos(100,70,-20);
    private final ReactorInputs.Fuel fuel=new ReactorInputs.Fuel(null,4000);
    private final ReactorLayout source=new ReactorLayout();
    private final ReactorConfig config=new ReactorConfig(64,128,16,4,100,80,20,25000,false,2400);

    ReactorDoctorTest() { source.set(1,1,rod); }

    private ReactorDoctor.Report check(ReactorConfig settings, ReactorParts.Part... available) {
        return new ReactorDoctor(origin,settings,fuel,null,List.of(available),()->false).diagnose(source);
    }

    private void replay(ReactorDoctor.Repair fix, ReactorConfig settings) {
        assertNotNull(fix);
        var sim=new ReactorSimulation(fix.layout(),settings,fuel,null);
        sim.start();
        for (int i=0; i<40000 && sim.status()==ReactorSimulation.Status.RUNNING; i++) sim.tick();
        assertEquals(ReactorSimulation.Status.STEADY,sim.status());
        assertTrue(sim.maxHeatSeen()<=settings.maxHeat());
        assertEquals(sim.maxHeatSeen(),fix.peak());
        assertEquals(sim.exportRate(),fix.export());
    }

    @Test void locatesPeakAndReplaysTheFixWithoutTouchingOriginal() {
        var report=check(config,rod,vent);
        assertTrue(report.alert());
        var hit=report.findings().getFirst();
        assertEquals(OVERHEAT,hit.code());
        assertEquals(origin.offset(2,1,2),hit.position());
        replay(report.repair(),config);
        assertEquals(1,report.repair().changes().size());
        assertFalse(source.blockCounts().containsKey(vent.id()));
    }
    @Test void stableAndUsefulCoolingIsNotAnIssue() {
        source.set(1,0,vent);
        var result=check(config,vent);
        assertFalse(result.alert());
        assertTrue(result.findings().isEmpty());
        assertNull(result.repair());
    }
    @Test void highlightsAnIsolatedVentAndVerifiesItsRemoval() {
        source.set(1,0,vent);
        source.set(0,2,vent);
        var result=check(config,vent);
        var hit=result.findings().getFirst();
        assertEquals(IDLE,hit.code());
        assertEquals(origin.offset(1,1,3),hit.position());
        replay(result.repair(),config);
        assertEquals(EMPTY,result.repair().layout().get(0,2).kind());
    }
    @Test void followsServerOutputCapAndDoesNotMutateThePortCount() {
        source.set(1,0,vent);
        var changed=new ReactorConfig(64,128,16,4,100,80,20,100,false,2400);
        var result=check(changed,vent);
        assertEquals(LIMITED,result.findings().getFirst().code());
        assertEquals(3,result.repair().addedPorts());
        assertEquals(1,source.energyPorts());
        assertEquals(384,result.repair().export());
        replay(result.repair(),changed);
    }
    @Test void safeModeStillReportsOverheatAndCannotInventARepair() {
        var safeMode=new ReactorConfig(64,128,16,4,100,80,20,25000,true,20);
        var result=check(safeMode,rod);
        assertEquals(OVERHEAT,result.findings().getFirst().code());
        assertNull(result.repair());
    }
    @Test void activeCoolingFixMustSurviveTheFullCoolantCycle() {
        replay(check(config,absorber).repair(),config);
    }
    @Test void timeLimitIsNotAStabilityProof() {
        var slow=new ReactorConfig(64,128,16,4,100,1_000_000,20,25000,false,2400);
        var result=check(slow,vent);
        assertEquals(UNKNOWN,result.findings().getFirst().code());
        assertNull(result.repair());
    }
    @Test void cancellationStopsObsoleteScan() {
        var doctor=new ReactorDoctor(origin,config,fuel,null,List.of(vent),()->true);
        assertThrows(CancellationException.class,()->doctor.diagnose(source));
    }
}
