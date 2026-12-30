package pl.piotr.wiadomosci;

import java.io.ByteArrayOutputStream;

/** Testy JVM wykrywania animowanych GIF/WebP (v0.32.0). */
public class AnimatedImagesTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) passed++;
        else { failed++; System.out.println("FAIL: " + name); }
    }

    private static byte[] gif(int frames) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{'G','I','F','8','9','a',1,0,1,0,0,0,0});
        for (int i = 0; i < frames; i++) {
            out.write(new byte[]{0x2C,0,0,0,0,1,0,1,0,0,2,2,0x44,1,0});
        }
        out.write(0x3B);
        return out.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        check("GIF 1 klatka nieanimowany",
                !AnimatedImages.isAnimatedBytes(gif(1)));
        check("GIF 2 klatki animowany",
                AnimatedImages.isAnimatedBytes(gif(2)));
        check("liczba klatek GIF", AnimatedImages.gifFrameCount(gif(3)) == 3);
        byte[] webpAnim = "RIFFxxxxWEBPVP8XANIM".getBytes("ASCII");
        byte[] webpStill = "RIFFxxxxWEBPVP8 ".getBytes("ASCII");
        check("WebP ANIM animowany", AnimatedImages.isAnimatedBytes(webpAnim));
        check("WebP statyczny", !AnimatedImages.isAnimatedBytes(webpStill));
        check("śmieci nieanimowane",
                !AnimatedImages.isAnimatedBytes(new byte[]{1,2,3}));
        check("MIME GIF", AnimatedImages.maybeAnimatedMime("image/gif"));
        check("MIME JPEG nie", !AnimatedImages.maybeAnimatedMime("image/jpeg"));
        System.out.println("AnimatedImagesTest: " + passed
                + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
