package local.kitchenhands;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Measures the actual posed item in model pixels. Generated item side quads follow its opaque silhouette. */
final class ToolContact {
    private final Vector3f[] vertices;
    private final Vector3f bladeEdge = new Vector3f();
    private float bladeBack, bladeFront;
    private final Vector3f scratch = new Vector3f();
    private Vector3f[] posedSpatula;
    private final Vector3f lipA = new Vector3f(6, 7, 0), lipB = new Vector3f(8, 5, 0);
    private float lipBack = -.5f, lipFront = .5f;

    static List<BakedQuad> faces(BakedModel model) {
        List<BakedQuad> quads = new ArrayList<>();
        var random = RandomSource.create(42);
        quads.addAll(model.getQuads(null, null, random));
        for (Direction face : Direction.values()) {
            random.setSeed(42);
            quads.addAll(model.getQuads(null, face, random));
        }
        return quads;
    }

    ToolContact(BakedModel model) {
        var quads = faces(model);
        // The transparent front and back of a generated sprite are full 16x16 rectangles.
        // Only its extruded edge quads describe the occupied area.
        boolean useEdges = !model.isGui3d() && quads.stream().anyMatch(q -> q.getDirection().getAxis() != Direction.Axis.Z);
        var points = new ArrayList<Vector3f>();
        for (BakedQuad quad : quads) {
            if (useEdges && quad.getDirection().getAxis() == Direction.Axis.Z) continue;
            int[] data = quad.getVertices();
            int stride = data.length / 4;
            for (int i = 0; i < 4; i++) {
                int offset = i * stride;
                points.add(new Vector3f(pixel(data[offset]), pixel(data[offset + 1]), pixel(data[offset + 2])));
            }
        }
        vertices = points.toArray(Vector3f[]::new);
        if (vertices.length != 0) {
            measureBlade();
            measureSpatula();
        }
    }

    // The silver lip is perpendicular to the shaft. The outer corners on its diagonal
    // share x+y even on generated sprites with a stair-stepped edge.
    private void measureSpatula() {
        float extent = -Float.MAX_VALUE;
        for (var p : vertices) extent = Math.max(extent, p.x + p.y);
        lipA.x = Float.MAX_VALUE;
        lipB.x = -Float.MAX_VALUE;
        lipBack = Float.MAX_VALUE;
        lipFront = -Float.MAX_VALUE;
        for (var p : vertices) {
            if (p.x + p.y < extent - .01f) continue;
            if (p.x <= lipA.x) lipA.set(p.x, p.y, 0);
            if (p.x >= lipB.x) lipB.set(p.x, p.y, 0);
            lipBack = Math.min(lipBack, p.z);
            lipFront = Math.max(lipFront, p.z);
        }
    }

    void spatulaPivot(Vector3f out) {
        out.set(lipA).add(lipB).mul(.5f);
    }

    void spatulaLip(Quaternionf rotation, float scale, float px, float py, Vector3f origin, Vector3f a, Vector3f b) {
        float z = rotation.transform(scratch.set(0, 0, 1)).y < 0 ? lipFront : lipBack;
        rotation.transform(a.set(lipA.x - px, lipA.y - py, z).mul(scale)).add(origin);
        rotation.transform(b.set(lipB.x - px, lipB.y - py, z).mul(scale)).add(origin);
    }

    // On Cookery's diagonal cleaver sprites the sharpened side runs from lower left to upper right.
    // Its pixel stair corners share the largest y-x. Average the two ends of that actual edge.
    private void measureBlade() {
        float reach = -Float.MAX_VALUE;
        for (var p : vertices) reach = Math.max(reach, p.y-p.x);
        float first = Float.POSITIVE_INFINITY, last = -first;
        bladeBack = first;
        bladeFront = last;
        for (var p : vertices) {
            if (p.y-p.x < reach-0.01f) continue;
            first = Math.min(first, p.x+p.y);
            last = Math.max(last, p.x+p.y);
            bladeBack = Math.min(bladeBack, p.z);
            bladeFront = Math.max(bladeFront, p.z);
        }
        float middle = (first+last)*0.5f;
        bladeEdge.set((middle-reach)*0.5f,(middle+reach)*0.5f,0);
    }

    Vector3f cuttingEdge(Quaternionf orientation, Vector3f out) {
        // The lower face of the edge changes when the cook turns the knife over for the other hand.
        orientation.transform(scratch.set(0,0,1));
        return out.set(bladeEdge.x,bladeEdge.y,scratch.y < 0 ? bladeFront : bladeBack);
    }

    private static float pixel(int bits) {
        return Float.intBitsToFloat(bits) * 16 - 8;
    }

    void fitSpatula(Quaternionf pose, float scale, float px, float py, float dx, float dz, float floor, Vector3f out) {
        if (posedSpatula == null) {
            posedSpatula = new Vector3f[vertices.length];
            for (int i = 0; i < vertices.length; i++) posedSpatula[i] = new Vector3f();
        }
        float lowest = Float.MAX_VALUE;
        for (int i = 0; i < vertices.length; i++) {
            transform(posedSpatula[i], vertices[i], pose, scale, px, py);
            lowest = Math.min(lowest, posedSpatula[i].y);
        }
        float y = vertices.length == 0 ? floor + scale * 8 : floor - lowest;
        float lip = 4.12f-y, wall = 4.94f;
        float minX = -Float.MAX_VALUE, maxX = Float.MAX_VALUE, minZ = minX, maxZ = maxX;
        // Keep the metal below the rim inside the pan. The shaft above the rim can extend outside it.
        for (int i=0; i<vertices.length; i+=4) {
            var previous = posedSpatula[i+3];
            for (int j=0; j<4; j++) {
                var scratch = posedSpatula[i+j];
                if (scratch.y < lip) {
                    minX = Math.max(minX, -wall-scratch.x); maxX = Math.min(maxX, wall-scratch.x);
                    minZ = Math.max(minZ, -wall-scratch.z); maxZ = Math.min(maxZ, wall-scratch.z);
                }
                if ((previous.y < lip) != (scratch.y < lip)) {
                    float t = (lip-previous.y)/(scratch.y-previous.y);
                    float x = Mth.lerp(t,previous.x,scratch.x), z = Mth.lerp(t,previous.z,scratch.z);
                    minX = Math.max(minX,-wall-x); maxX = Math.min(maxX,wall-x);
                    minZ = Math.max(minZ,-wall-z); maxZ = Math.min(maxZ,wall-z);
                }
                previous = scratch;
            }
        }
        out.set(Mth.clamp(dx,minX,maxX)+8, y, Mth.clamp(dz,minZ,maxZ)+8);
    }

    private static void transform(Vector3f out, Vector3f in, Quaternionf q, float scale, float px, float py) {
        q.transform(out.set(in.x - px, in.y - py, in.z).mul(scale));
    }

}
