package com.onip.facm01.agent;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class AvatarImageTest {

    // Photo « de téléphone » 1600 x 1200 : moitié gauche rouge, moitié droite bleue, avec du grain.
    private static byte[] photo(String format) throws Exception {
        BufferedImage image = new BufferedImage(1600, 1200, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(1);
        for (int y = 0; y < 1200; y++) {
            for (int x = 0; x < 1600; x++) {
                int n = random.nextInt(40);
                image.setRGB(x, y, (x < 800 ? new Color(200 + n, n, n) : new Color(n, n, 200 + n)).getRGB());
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    // Insère un segment EXIF avec cette orientation juste après l'en-tête du JPEG.
    private static byte[] withOrientation(byte[] jpeg, int orientation) {
        byte[] exif = {(byte) 0xFF, (byte) 0xE1, 0, 34, 'E', 'x', 'i', 'f', 0, 0, 'M', 'M', 0, 42, 0, 0, 0, 8,
                0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0, 0, 0, 0, 0};
        byte[] out = new byte[jpeg.length + exif.length];
        System.arraycopy(jpeg, 0, out, 0, 2);
        System.arraycopy(exif, 0, out, 2, exif.length);
        System.arraycopy(jpeg, 2, out, 2 + exif.length, jpeg.length - 2);
        return out;
    }

    @Test
    void shrinksLargePhotos() throws Exception {
        for (String format : new String[]{"jpg", "png"}) {
            byte[] small = AvatarImage.shrink(photo(format)).orElseThrow();
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(small));
            assertThat(small.length).isLessThan(60 * 1024);
            assertThat(image.getHeight()).isEqualTo(AvatarImage.SIDE);
            assertThat(new Color(image.getRGB(20, 100)).getRed()).isGreaterThan(150);
        }
    }

    @Test
    void keepsPhoneOrientation() throws Exception {
        byte[] sideways = withOrientation(photo("jpg"), 6);
        assertThat(AvatarImage.exifOrientation(sideways)).isEqualTo(6);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(AvatarImage.shrink(sideways).orElseThrow()));
        // Orientation 6 : à tourner d'un quart de tour à droite, la gauche (rouge) passe en haut.
        assertThat(image.getWidth()).isEqualTo(AvatarImage.SIDE);
        assertThat(image.getHeight()).isGreaterThan(AvatarImage.SIDE);
        assertThat(new Color(image.getRGB(100, 20)).getRed()).isGreaterThan(150);
        assertThat(new Color(image.getRGB(100, image.getHeight() - 20)).getBlue()).isGreaterThan(150);
    }

    @Test
    void leavesUnreadableImagesAlone() {
        assertThat(AvatarImage.shrink(new byte[]{1, 2, 3})).isEmpty();
        assertThat(AvatarImage.shrink(null)).isEmpty();
    }
}
