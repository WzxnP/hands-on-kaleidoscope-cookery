package local.kitchenhands;

import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Adapted from Hands-On Delight's ToolStroke.orient for Cookery's own generated item sprites. */
final class HeldToolPose {
    // The renderer uses ItemDisplayContext.NONE. Coordinates are centered baked model pixels.
    // The shaft follows the diagonal of Cookery's shovel sprite. ToolContact anchors its baked lip.
    static final HeldToolPose SPATULA = new HeldToolPose(7, 6, -4.5f, -5.5f, 0, 0, 1);
    // The sharpened long side extends towards the upper-left in the iron cleaver texture.
    // Anchor its midpoint, and map the direction across the blade from the spine to the edge down.
    static final HeldToolPose CLEAVER = new HeldToolPose(-1f, 4.5f, -4.5f, -5.5f, -1, 1, 0);
    private static final float DIAGONAL = (float)Math.sqrt(0.5);
    private static final Matrix3f CLEAVER_BLADE = new Matrix3f().set(
            new Vector3f(-DIAGONAL, -DIAGONAL, 0), new Vector3f(-DIAGONAL, DIAGONAL, 0), new Vector3f(0,0,-1)).transpose();

    private final Matrix3f from;
    private final Matrix3f to = new Matrix3f();
    private final Vector3f grip = new Vector3f(), face = new Vector3f(), cross = new Vector3f();

    private HeldToolPose(float tipX, float tipY, float gripX, float gripY, float x, float y, float z) {
        grip.set(gripX-tipX, gripY-tipY, 0);
        face.set(x, y, z);
        from = basis(new Matrix3f()).transpose();
    }

    // Keep the two axes orthonormal before composing the source and desired tool frames.
    private Matrix3f basis(Matrix3f matrix) {
        grip.normalize();
        face.fma(-face.dot(grip), grip).normalize();
        grip.cross(face, cross);
        return matrix.set(grip, face, cross);
    }

    void alongMark(boolean right, Vector3f tangent, Quaternionf result) {
        // BoardBehavior normalizes the cut angle into (-90°, 90°]. Its fixed-display
        // knife then points the handle along the negative tangent of that cut.
        grip.set(tangent);
        boolean depthwise = Math.abs(grip.x) < 1.0e-5f;
        if (depthwise ? grip.z > 0 : right == (grip.x > 0)) grip.negate();
        float lean = (right ? 1 : -1) * (float)Math.tan(Math.toRadians(20));
        face.set(-grip.z * lean, -1, grip.x * lean);
        result.setFromNormalized(basis(to).mul(CLEAVER_BLADE));
    }

    private void cameraNear(StationView view, Vector3f out) {
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        var look = camera.getLookVector();
        var center = view.toWorld(8, 0, 8);
        var localX = view.toWorld(9, 0, 8).subtract(center);
        var localZ = view.toWorld(8, 0, 9).subtract(center);
        float nearX = (float)-(look.x() * localX.x + look.y() * localX.y + look.z() * localX.z);
        float nearZ = (float)-(look.x() * localZ.x + look.y() * localZ.y + look.z() * localZ.z);
        out.set(nearX, 0, nearZ);
        if (out.lengthSquared() < 1.0e-6f) {
            // Looking straight down, screen-down still identifies the cook's side of the pan.
            var up = camera.getUpVector();
            out.x = (float)-(up.x * localX.x + up.y * localX.y + up.z * localX.z);
            out.z = (float)-(up.x * localZ.x + up.y * localZ.y + up.z * localZ.z);
        }
        out.normalize();
    }

    void spatula(StationView view, boolean right, float dx, float dz, float bankX, float bankZ, boolean pressed, Quaternionf result) {
        cameraNear(view, grip);
        float nearX = grip.x, nearZ = grip.z;
        float side = right ? 1f : -1f;
        // Aim the wooden shaft at the same wrist as the edge crosses the pan.
        grip.set(7.2f*nearX + side*6.0f*nearZ - dx, 0, 7.2f*nearZ - side*6.0f*nearX - dz).normalize();
        float toX = (5f - dx * Math.signum(grip.x)) / Math.max(.001f,Math.abs(grip.x));
        float toZ = (5f - dz * Math.signum(grip.z)) / Math.max(.001f,Math.abs(grip.z));
        float toWall = Math.max(.85f,Math.min(toX,toZ) - .65f);
        grip.y = pressed ? Math.max(.38f, 2.75f/toWall) : .67f;
        face.set(bankX, 1, bankZ);
        result.setFromNormalized(basis(to).mul(from));
    }

}
