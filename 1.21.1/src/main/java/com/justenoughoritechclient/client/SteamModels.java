package com.justenoughoritechclient.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.justenoughoritechclient.JustEnoughOritech;
import com.justenoughoritechclient.network.SteamSnapshot;
import com.justenoughoritechclient.sim.ReactorLayout.Placement;
import com.justenoughoritechclient.steam.SteamLayout;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.joml.Quaternionf;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The two Oritech machines use their packaged block models until assembled. Read their
 * cuboids and numeric working tracks from the active resource pack for the GUI only.
 * No fake client level, controller ticking or packaged copy of Oritech assets is needed.
 */
final class SteamModels {
    private static SteamModels loaded;
    private final ResourceManager resources;
    private final Mesh engine, generator;

    private SteamModels(ResourceManager resources) {
        this.resources = resources;
        engine = load(SteamSnapshot.ENGINE);
        generator = load(SteamSnapshot.GENERATOR);
    }

    static SteamModels forPreview(List<Placement> blocks) {
        if (blocks.isEmpty() || !SteamLayout.CORE.equals(blocks.getFirst().blockId())
                || blocks.stream().noneMatch(p -> SteamSnapshot.ENGINE.equals(p.blockId()))) return null;
        var resources = Minecraft.getInstance().getResourceManager();
        if (loaded == null || resources != loaded.resources) loaded = new SteamModels(resources);
        if (loaded.engine == null || loaded.generator == null) return null;
        return loaded;
    }

    boolean replaces(Placement p) {
        return p.blockId().equals(SteamLayout.CORE) || p.blockId().equals(SteamSnapshot.ENGINE)
                || p.blockId().equals(SteamSnapshot.GENERATOR);
    }

    void draw(PoseStack pose, MultiBufferSource.BufferSource buffers, List<Placement> blocks) {
        double seconds = System.nanoTime() / 1.0e9;
        for (var mesh : List.of(engine,generator)) {
            var layer = RenderType.entityCutoutNoCull(mesh.texture);
            var out = buffers.getBuffer(layer);
            float time = (float)(seconds % mesh.duration);
            for (var p : blocks) {
                if (!mesh.id.equals(p.blockId())) continue;
                pose.pushPose();
                pose.translate(p.x()+0.5f,p.y(),p.z()+0.5f);
                float yaw = switch (p.properties().getOrDefault("facing","east")) {
                    case "east" -> 90;
                    case "west" -> -90;
                    case "north" -> 180;
                    default -> 0;
                };
                pose.mulPose(new Quaternionf().rotateY((float)Math.toRadians(yaw)));
                pose.scale(0.0625f,0.0625f,0.0625f);
                for (var bone : mesh.bones) bone.draw(pose,out,time);
                pose.popPose();
            }
            buffers.endBatch(layer);
        }
    }

    private record Mesh(String id, ResourceLocation texture, float duration, List<Bone> bones) {}
    private record Vec(float x,float y,float z) {
        static final Vec ZERO = new Vec(0,0,0);
        static Vec read(JsonElement raw) {
            if (raw==null) return ZERO;
            var a=(raw.isJsonObject()?raw.getAsJsonObject().get("vector"):raw).getAsJsonArray();
            return new Vec(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat());
        }
        Vec plus(Vec b) { return new Vec(x+b.x,y+b.y,z+b.z); }
        void rotate(PoseStack pose,Vec pivot) {
            if (x==0 && y==0 && z==0) return;
            float rad=(float)Math.PI/180f;
            pose.translate(pivot.x,pivot.y,pivot.z);
            pose.mulPose(new Quaternionf().rotateZYX(z*rad,y*rad,x*rad));
            pose.translate(-pivot.x,-pivot.y,-pivot.z);
        }
    }

    private record Key(float time,Vec value,String easing) {}
    private record Track(List<Key> keys) {
        static Track read(JsonObject anim,String property) {
            var keys=new ArrayList<Key>();
            if (anim!=null && anim.has(property)) {
                for (var entry:anim.getAsJsonObject(property).entrySet()) {
                    var value=entry.getValue();
                    String easing=value.isJsonObject() && value.getAsJsonObject().has("easing")
                            ? value.getAsJsonObject().get("easing").getAsString() : "";
                    keys.add(new Key(Float.parseFloat(entry.getKey()),Vec.read(value),easing));
                }
                keys.sort(java.util.Comparator.comparingDouble(Key::time));
            }
            return new Track(keys);
        }
        Vec at(float t) {
            if (keys.isEmpty()) return Vec.ZERO;
            var a=keys.getFirst();
            if (t<=a.time) return a.value;
            for (int i=1;i<keys.size();i++) {
                var b=keys.get(i);
                if (t<=b.time) {
                    float f=(t-a.time)/(b.time-a.time);
                    if (b.easing.equals("easeInQuad")) f*=f;
                    if (b.easing.equals("easeOutQuad")) f*=2-f;
                    var p=a.value; var q=b.value;
                    return new Vec(p.x+(q.x-p.x)*f,p.y+(q.y-p.y)*f,p.z+(q.z-p.z)*f);
                }
                a=b;
            }
            return a.value;
        }
    }

    private record Bone(Vec pivot,Vec rotation,Track turn,Track move,List<Cube> cubes) {
        void draw(PoseStack pose, VertexConsumer out,float time) {
            pose.pushPose();
            var offset=move.at(time);
            pose.translate(offset.x,offset.y,offset.z);
            rotation.plus(turn.at(time)).rotate(pose,pivot);
            for (var cube:cubes) {
                pose.pushPose();
                cube.rotation.rotate(pose,cube.pivot);
                for (var face:cube.faces) face.draw(pose.last(),out);
                pose.popPose();
            }
            pose.popPose();
        }
    }

    private record Face(Direction side,Vec[] points,float u,float v,float u2,float v2) {
        void draw(PoseStack.Pose pose,VertexConsumer out) {
            for (int i=0;i<4;i++) {
                var p=points[i];
                out.addVertex(pose,p.x,p.y,p.z).setColor(0xFFFFFFFF)
                        .setUv(i==0||i==3?u:u2,i<2?v:v2)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0)
                        .setNormal(pose,side.getStepX(),side.getStepY(),side.getStepZ());
            }
        }
    }

    // Corner indices use X, Y and Z as bits 0, 1 and 2. Each face starts at its texture's top left.
    private static final Map<Direction,int[]> CORNERS=Map.of(
            Direction.NORTH,new int[]{3,2,0,1}, Direction.SOUTH,new int[]{6,7,5,4},
            Direction.WEST,new int[]{2,6,4,0}, Direction.EAST,new int[]{7,3,1,5},
            Direction.UP,new int[]{2,3,7,6}, Direction.DOWN,new int[]{4,5,1,0});

    private record Cube(Vec pivot, Vec rotation, List<Face> faces) {
        static Cube read(JsonObject cube,float w,float h) {
            Vec o=Vec.read(cube.get("origin")), s=Vec.read(cube.get("size"));
            float pad=cube.has("inflate")?cube.get("inflate").getAsFloat():0;
            Vec[] corners=new Vec[8];
            for (int i=0;i<8;i++) corners[i]=new Vec(o.x+((i&1)==0?-pad:s.x+pad),
                    o.y+((i&2)==0?-pad:s.y+pad),o.z+((i&4)==0?-pad:s.z+pad));
            var faces=new ArrayList<Face>();
            var uv=cube.get("uv");
            for (var side:Direction.values()) {
                float u,v,du,dv;
                if (uv.isJsonArray()) {
                    float x=(int)s.x,y=(int)s.y,z=(int)s.z;
                    u=uv.getAsJsonArray().get(0).getAsFloat()+switch(side){
                        case WEST -> 0; case NORTH,UP -> z; case EAST,DOWN -> z+x; case SOUTH -> 2*z+x;
                    };
                    v=uv.getAsJsonArray().get(1).getAsFloat()+(side==Direction.UP?0:z);
                    du=side.getAxis()==Direction.Axis.X?z:x;
                    dv=side==Direction.DOWN?-z:side==Direction.UP?z:y;
                } else {
                    var face=uv.getAsJsonObject().getAsJsonObject(side.getSerializedName());
                    if (face==null) continue;
                    var start=face.getAsJsonArray("uv"); var size=face.getAsJsonArray("uv_size");
                    u=start.get(0).getAsFloat();v=start.get(1).getAsFloat();
                    du=size.get(0).getAsFloat();dv=size.get(1).getAsFloat();
                }
                int[] indices=CORNERS.get(side);
                faces.add(new Face(side,new Vec[]{corners[indices[0]],corners[indices[1]],corners[indices[2]],corners[indices[3]]},
                        u/w,v/h,(u+du)/w,(v+dv)/h));
            }
            return new Cube(Vec.read(cube.get("pivot")),Vec.read(cube.get("rotation")),faces);
        }
    }

    private JsonObject read(String path) throws IOException {
        try (var reader=resources.openAsReader(ResourceLocation.fromNamespaceAndPath("oritech",path))) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private Mesh load(String id) {
        try {
            String name=id.substring(id.indexOf(':')+1);
            var geo=read("geo/block/models/"+name+".geo.json")
                    .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            var description=geo.getAsJsonObject("description");
            float w=description.get("texture_width").getAsFloat(), h=description.get("texture_height").getAsFloat();
            var animation=read("animations/block/models/"+name+".animation.json")
                    .getAsJsonObject("animations").getAsJsonObject("working");
            var bones=new ArrayList<Bone>();
            for (var entry:geo.getAsJsonArray("bones")) {
                var b=entry.getAsJsonObject();
                if (!b.has("cubes")) continue;
                var track=animation.getAsJsonObject("bones").getAsJsonObject(b.get("name").getAsString());
                var cubes=new ArrayList<Cube>();
                for (var cube:b.getAsJsonArray("cubes")) cubes.add(Cube.read(cube.getAsJsonObject(),w,h));
                bones.add(new Bone(Vec.read(b.get("pivot")),Vec.read(b.get("rotation")),
                        Track.read(track,"rotation"),Track.read(track,"position"),cubes));
            }
            var texture=ResourceLocation.fromNamespaceAndPath("oritech","textures/block/models/"+name+".png");
            if (resources.getResource(texture).isEmpty() || bones.isEmpty()) return null;
            return new Mesh(id,texture,animation.get("animation_length").getAsFloat(),bones);
        } catch (IOException | RuntimeException ex) {
            JustEnoughOritech.LOGGER.warn("Using block preview for {}",id,ex);
            return null;
        }
    }
}
