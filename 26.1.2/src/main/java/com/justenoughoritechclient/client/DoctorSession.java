package com.justenoughoritechclient.client;

import com.justenoughoritechclient.design.ReactorWorldScanner;
import com.justenoughoritechclient.sim.ReactorDoctor;
import com.justenoughoritechclient.sim.ReactorDoctor.Finding;
import com.justenoughoritechclient.sim.ReactorDoctor.Report;
import com.justenoughoritechclient.sim.ReactorParts;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.justenoughoritechclient.client.SimulatorWidget.tr;

/** Transient state belonging only to a Scan. Never edits the world or an inventory. */
final class DoctorSession {
    enum Page { SUMMARY, DETAILS, PLAN }
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final BlockPos origin;
    private final Object level;
    private final int revision;
    Report report;
    Page page=Page.SUMMARY;
    private int index;
    private int returnIndex;
    private boolean previousLayers;
    private int previousLayer;

    private DoctorSession(Workbench wb, BlockPos origin) {
        this.origin=origin;
        level=Minecraft.getInstance().level;
        revision=wb.revision();
    }

    static void scan(Workbench wb, ReactorWorldScanner.Inspection inspection, Executor executor) {
        ProjectionController.markDiagnostic(null);
        wb.cancelAutoDesign();
        wb.reset();
        wb.clearBlueprintStatus();
        wb.blocksMode=false;
        wb.designStatus=null;
        if (inspection.result().isEmpty()) {
            var session=new DoctorSession(wb,null);
            session.report=Report.structural(inspection.issues());
            wb.doctor=session;
            wb.blueprintStatus=tr("doctor.not_loaded");
            wb.blueprintStatusError=true;
            return;
        }
        var scan=inspection.result().get();
        var layout=scan.layout();
        wb.loadBlueprint("Reactor "+layout.width()+"x"+layout.length()+"x"+layout.height(),layout);
        wb.blueprintStatus=tr("blueprint_scanned_short",layout.width(),layout.length(),layout.height());
        wb.refreshInputs(true);
        wb.refreshParts();
        if (!ClientRuntimeConfig.isReactorUsable() || !wb.inputs.available()) return;
        var session=new DoctorSession(wb,scan.origin());
        wb.doctor=session;
        var fuel=wb.inputs.fuels().get(Math.floorMod(wb.selectedFuel,wb.inputs.fuels().size()));
        var coolant=wb.inputs.coolants().get(Math.floorMod(wb.selectedCoolant,wb.inputs.coolants().size()));
        var doctor=new ReactorDoctor(scan.origin(),ClientRuntimeConfig.config(),fuel,coolant,wb.parts,session.cancelled::get);
        CompletableFuture.supplyAsync(() -> doctor.diagnose(layout),executor)
                .whenCompleteAsync((result,error) -> {
                    if (!session.current(wb)) return;
                    if (error!=null) {
                        com.mojang.logging.LogUtils.getLogger().error("Reactor inspection failed",error);
                        session.report=Report.structural(List.of(new Finding(ReactorDoctor.Code.FAILED,null)));
                    } else session.report=result;
                },Minecraft.getInstance());
    }

    boolean current(Workbench wb) {
        return !cancelled.get() && wb.doctor==this && wb.revision()==revision && Minecraft.getInstance().level==level;
    }

    void cancel() { cancelled.set(true); }

    int pages() {
        if (page==Page.DETAILS) return report.findings().size();
        var plan=report.repair();
        return plan.changes().size()+(plan.addedPorts()>0 ? 1 : 0);
    }

    int number() { return index+1; }

    void open(Page next,Workbench wb) {
        if (page==Page.SUMMARY) {
            previousLayers=wb.layersMode;
            previousLayer=wb.selectedLayer;
        }
        if (next==Page.PLAN) returnIndex=index;
        if (next==Page.SUMMARY) {
            wb.layersMode=previousLayers;
            wb.selectedLayer=previousLayer;
            wb.resetPreviewView();
        }
        index=page==Page.PLAN && next==Page.DETAILS ? returnIndex : 0;
        page=next;
        focus(wb);
    }

    void step(int by,Workbench wb) {
        index=Math.floorMod(index+by,pages());
        focus(wb);
    }

    BlockPos position() {
        if (page==Page.SUMMARY) return null;
        if (page==Page.DETAILS) return report.findings().get(index).position();
        var changes=report.repair().changes();
        return index<changes.size() ? changes.get(index).position() : null;
    }

    BlockPos focusCell() {
        var pos=position();
        return pos==null || origin==null ? null : pos.subtract(origin);
    }

    private void focus(Workbench wb) {
        var p=focusCell();
        if (p==null) return;
        wb.cursorX=p.getX()-1;
        wb.cursorZ=p.getZ()-1;
        wb.gridOffsetX=Math.clamp(wb.cursorX-2,0,Math.max(0,wb.layout.width()-5));
        wb.gridOffsetZ=Math.clamp(wb.cursorZ-2,0,Math.max(0,wb.layout.length()-5));
        wb.selectedLayer=p.getY()-1;
        wb.layersMode=true;
        wb.resetPreviewView();
    }

    void mark(Workbench wb) {
        if (current(wb) && position()!=null) ProjectionController.markDiagnostic(position());
    }

    void apply(Workbench wb) {
        if (!current(wb) || page!=Page.PLAN || report.repair()==null) return;
        var plan=report.repair();
        wb.recordUndo();
        wb.layout.replaceWith(plan.layout());
        wb.edited();
        wb.designStatus=tr("doctor.applied",plan.peak(),plan.export());
    }

    Component headline() {
        if (report==null) return tr("doctor.scanning");
        if (report.peak()<0) return tr("doctor.structure");
        if (report.alert()) return tr("doctor.hot");
        if (report.findings().isEmpty()) return tr("doctor.ok");
        if (report.findings().getFirst().code()==ReactorDoctor.Code.UNKNOWN) return tr("doctor.unknown_title");
        return tr("doctor.warnings",report.findings().size());
    }

    private static Component partName(ReactorParts.Part p) {
        if (p.kind()==ReactorParts.Kind.EMPTY) return tr("empty");
        return p.block()==null ? Component.literal(p.label()) : p.block().getName();
    }

    Component detail() {
        if (page==Page.PLAN) {
            var plan=report.repair();
            if (index>=plan.changes().size()) return tr("doctor.add_ports",plan.addedPorts());
            var change=plan.changes().get(index);
            return tr("doctor.replace",partName(change.before()),partName(change.after()));
        }
        var finding=report.findings().get(index);
        var args=finding.args().clone();
        for (int i=0; i<args.length; i++) if (args[i] instanceof ReactorParts.Part p) args[i]=partName(p);
        return tr("doctor.issue."+finding.code().name().toLowerCase(Locale.ROOT),args);
    }
}
