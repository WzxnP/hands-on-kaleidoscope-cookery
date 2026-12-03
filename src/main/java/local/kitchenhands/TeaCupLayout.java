package local.kitchenhands;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.world.phys.Vec3;

/** Liquid-face UVs and brew colors from Cookery's native tea models. */
final class TeaCupLayout {
    static Vec3 teaFace(BakedQuad quad, boolean tilted) {
        var sprite=quad.getSprite();
        int[] data=quad.getVertices();
        int stride=data.length/4;
        float x=0,y=0,z=0,u=0,v=0;
        for (int i=0;i<4;i++) {
            int j=i*stride;
            x+=Float.intBitsToFloat(data[j]); y+=Float.intBitsToFloat(data[j+1]); z+=Float.intBitsToFloat(data[j+2]);
            u+=sprite.getUOffset(Float.intBitsToFloat(data[j+4]));
            v+=sprite.getVOffset(Float.intBitsToFloat(data[j+5]));
        }
        // All eight Cookery tea textures reserve one patch for the exposed liquid.
        if (Math.abs(u*4-(tilted ? 10.75f : 8.75f))>.03f || Math.abs(v*4-(tilted ? 3.5f : 3.75f))>.03f) return null;
        return new Vec3(x*.25f,y*.25f,z*.25f);
    }

    static int color(String tea) {
        return switch (tea) {
            case "oolong" -> 0xfff3a65b;
            case "biluochun" -> 0xffd6eca1;
            case "flower_tea" -> 0xffbada78;
            case "sakura_fubuki" -> 0xffffd08a;
            case "tieguanyin" -> 0xffdee77a;
            case "butter_tea" -> 0xffeeeeee;
            case "mystery_tea" -> 0xffbe98d8;
            default -> 0xffefde76;
        };
    }
    private TeaCupLayout() {}
}
