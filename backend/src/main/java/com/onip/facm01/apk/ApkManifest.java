package com.onip.facm01.apk;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Lit la version (versionName) et le numéro de version (versionCode) dans le AndroidManifest.xml
 * binaire d'un APK (format AXML : pool de chaînes, table des ressources, éléments).
 */
final class ApkManifest {

    record Version(int code, String name) {
    }

    private static final int RES_STRING_POOL = 0x0001;
    private static final int RES_XML = 0x0003;
    private static final int RES_XML_RESOURCE_MAP = 0x0180;
    private static final int RES_XML_START_ELEMENT = 0x0102;
    private static final int ATTR_VERSION_CODE = 0x0101021b;
    private static final int ATTR_VERSION_NAME = 0x0101021c;
    private static final int TYPE_STRING = 0x03;
    private static final int UTF8_FLAG = 0x100;

    private ApkManifest() {
    }

    /** Version lue, ou exception IllegalArgumentException si le manifeste est illisible. */
    static Version lire(byte[] axml) {
        try {
            ByteBuffer b = ByteBuffer.wrap(axml).order(ByteOrder.LITTLE_ENDIAN);
            if ((b.getShort(0) & 0xffff) != RES_XML) {
                throw new IllegalArgumentException("manifeste non binaire");
            }
            String[] chaines = new String[0];
            int[] ressources = new int[0];
            int pos = b.getShort(2) & 0xffff;
            while (pos + 8 <= axml.length) {
                int type = b.getShort(pos) & 0xffff;
                int entete = b.getShort(pos + 2) & 0xffff;
                int taille = b.getInt(pos + 4);
                if (taille < 8 || pos + taille > axml.length) {
                    break;
                }
                if (type == RES_STRING_POOL) {
                    chaines = chaines(b, pos);
                } else if (type == RES_XML_RESOURCE_MAP) {
                    ressources = new int[(taille - entete) / 4];
                    for (int i = 0; i < ressources.length; i++) {
                        ressources[i] = b.getInt(pos + entete + 4 * i);
                    }
                } else if (type == RES_XML_START_ELEMENT) {
                    int nom = b.getInt(pos + entete + 4);
                    if (nom >= 0 && nom < chaines.length && "manifest".equals(chaines[nom])) {
                        return attributs(b, pos, entete, chaines, ressources);
                    }
                }
                pos += taille;
            }
        } catch (IndexOutOfBoundsException e) {
            // structure tronquée : traité ci-dessous
        }
        throw new IllegalArgumentException("Version introuvable dans le manifeste de l'APK.");
    }

    private static Version attributs(ByteBuffer b, int pos, int entete, String[] chaines, int[] ressources) {
        int ext = pos + entete;
        int debut = b.getShort(ext + 8) & 0xffff;
        int pas = b.getShort(ext + 10) & 0xffff;
        int nombre = b.getShort(ext + 12) & 0xffff;
        Integer code = null;
        String name = null;
        for (int i = 0; i < nombre; i++) {
            int a = ext + debut + i * pas;
            int nom = b.getInt(a + 4);
            int brut = b.getInt(a + 8);
            int typeDonnee = b.get(a + 15) & 0xff;
            int donnee = b.getInt(a + 16);
            int res = nom >= 0 && nom < ressources.length ? ressources[nom] : 0;
            String libelle = nom >= 0 && nom < chaines.length ? chaines[nom] : "";
            if (res == ATTR_VERSION_CODE || "versionCode".equals(libelle)) {
                code = donnee;
            } else if (res == ATTR_VERSION_NAME || "versionName".equals(libelle)) {
                int idx = brut >= 0 ? brut : typeDonnee == TYPE_STRING ? donnee : -1;
                name = idx >= 0 && idx < chaines.length ? chaines[idx] : null;
            }
        }
        if (code == null || code <= 0 || name == null || name.isBlank()) {
            throw new IllegalArgumentException("Version introuvable dans le manifeste de l'APK.");
        }
        return new Version(code, name.strip());
    }

    private static String[] chaines(ByteBuffer b, int pos) {
        int entete = b.getShort(pos + 2) & 0xffff;
        int nombre = b.getInt(pos + 8);
        int drapeaux = b.getInt(pos + 16);
        int debutChaines = b.getInt(pos + 20);
        boolean utf8 = (drapeaux & UTF8_FLAG) != 0;
        String[] out = new String[nombre];
        for (int i = 0; i < nombre; i++) {
            int o = pos + debutChaines + b.getInt(pos + entete + 4 * i);
            if (utf8) {
                int[] l1 = longueur8(b, o);
                int[] l2 = longueur8(b, o + l1[1]);
                byte[] octets = new byte[l2[0]];
                b.get(o + l1[1] + l2[1], octets);
                out[i] = new String(octets, StandardCharsets.UTF_8);
            } else {
                int n = b.getShort(o) & 0xffff;
                int saut = 2;
                if ((n & 0x8000) != 0) {
                    n = ((n & 0x7fff) << 16) | (b.getShort(o + 2) & 0xffff);
                    saut = 4;
                }
                byte[] octets = new byte[n * 2];
                b.get(o + saut, octets);
                out[i] = new String(octets, StandardCharsets.UTF_16LE);
            }
        }
        return out;
    }

    /** Longueur UTF-8 du pool (1 ou 2 octets) : {valeur, octets lus}. */
    private static int[] longueur8(ByteBuffer b, int o) {
        int v = b.get(o) & 0xff;
        if ((v & 0x80) != 0) {
            return new int[]{((v & 0x7f) << 8) | (b.get(o + 1) & 0xff), 2};
        }
        return new int[]{v, 1};
    }
}
