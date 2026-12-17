package com.onip.facm01.agent;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Optional;

/**
 * Réduit une photo de profil à la taille d'un avatar. La photo est recopiée dans chaque page du
 * tableau de bord (et dans les réponses de l'app) : une photo de téléphone de plus d'un Mo y serait
 * retéléchargée à chaque page, et à chaque lettre tapée dans une recherche.
 */
public final class AvatarImage {

    static final int SIDE = 320;

    private AvatarImage() {
    }

    /** JPEG réduit et redressé, ou vide si l'image est illisible ici (ex. WebP) ou ne gagne rien. */
    public static Optional<byte[]> shrink(byte[] photo) {
        if (photo == null || photo.length == 0) {
            return Optional.empty();
        }
        try {
            BufferedImage source = read(photo);
            if (source == null) {
                return Optional.empty();
            }
            byte[] jpeg = write(upright(scale(source), exifOrientation(photo)));
            return jpeg.length < photo.length ? Optional.of(jpeg) : Optional.empty();
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    // Lecture sous-échantillonnée : une photo de 12 mégapixels ne tient pas en entier en mémoire.
    private static BufferedImage read(byte[] photo) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(photo))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int step = Math.max(1, Math.min(reader.getWidth(0), reader.getHeight(0)) / (SIDE * 2));
                ImageReadParam param = reader.getDefaultReadParam();
                param.setSourceSubsampling(step, step, 0, 0);
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        }
    }

    // Plus petit côté ramené à SIDE (l'avatar rond recadre le reste) ; jamais agrandie.
    private static BufferedImage scale(BufferedImage source) {
        double ratio = Math.min(1.0, (double) SIDE / Math.min(source.getWidth(), source.getHeight()));
        int w = Math.max(1, (int) Math.round(source.getWidth() * ratio));
        int h = Math.max(1, (int) Math.round(source.getHeight() * ratio));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(source, 0, 0, w, h, Color.WHITE, null);
        g.dispose();
        return out;
    }

    // Le JPEG réécrit perd l'indication « photo prise de côté » : on tourne donc les pixels.
    static BufferedImage upright(BufferedImage in, int orientation) {
        if (orientation < 2 || orientation > 8) {
            return in;
        }
        int w = in.getWidth();
        int h = in.getHeight();
        boolean swap = orientation >= 5;
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = in.getRGB(x, y);
                switch (orientation) {
                    case 2 -> out.setRGB(w - 1 - x, y, rgb);
                    case 3 -> out.setRGB(w - 1 - x, h - 1 - y, rgb);
                    case 4 -> out.setRGB(x, h - 1 - y, rgb);
                    case 5 -> out.setRGB(y, x, rgb);
                    case 6 -> out.setRGB(h - 1 - y, x, rgb);
                    case 7 -> out.setRGB(h - 1 - y, w - 1 - x, rgb);
                    default -> out.setRGB(y, w - 1 - x, rgb);
                }
            }
        }
        return out;
    }

    private static byte[] write(BufferedImage image) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (var out = ImageIO.createImageOutputStream(bytes)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.85f);
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    // Orientation EXIF (1 à 8) d'un JPEG, 1 si absente : segment APP1 « Exif », étiquette 0x0112.
    static int exifOrientation(byte[] b) {
        if (b.length < 4 || (b[0] & 0xFF) != 0xFF || (b[1] & 0xFF) != 0xD8) {
            return 1;
        }
        int p = 2;
        while (p + 4 <= b.length && (b[p] & 0xFF) == 0xFF) {
            int marker = b[p + 1] & 0xFF;
            int length = u16(b, p + 2, false);
            if (marker == 0xDA || length < 2) {
                return 1;
            }
            int tiff = p + 10;
            if (marker == 0xE1 && tiff + 8 <= b.length && b[p + 4] == 'E' && b[p + 5] == 'x' && b[p + 6] == 'i' && b[p + 7] == 'f') {
                boolean little = b[tiff] == 'I';
                int ifd = tiff + (little ? u16(b, tiff + 4, true) : u16(b, tiff + 6, false));
                if (ifd + 2 > b.length) {
                    return 1;
                }
                int count = u16(b, ifd, little);
                for (int i = 0; i < count && ifd + 14 + i * 12 <= b.length; i++) {
                    int entry = ifd + 2 + i * 12;
                    if (u16(b, entry, little) == 0x0112) {
                        int value = u16(b, entry + 8, little);
                        return value >= 1 && value <= 8 ? value : 1;
                    }
                }
                return 1;
            }
            p += 2 + length;
        }
        return 1;
    }

    private static int u16(byte[] b, int i, boolean little) {
        int first = b[i] & 0xFF;
        int second = b[i + 1] & 0xFF;
        return little ? second << 8 | first : first << 8 | second;
    }
}
