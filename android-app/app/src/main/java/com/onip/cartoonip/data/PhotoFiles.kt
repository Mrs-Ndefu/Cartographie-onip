package com.onip.cartoonip.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object PhotoFiles {

    // Une photo de fiche par jeton unique (galerie jusqu'à MAX_HOUSEHOLD_PHOTOS) — un jeton (pas
    // un simple index 0..3) pour que retirer une photo du milieu de la galerie ne fasse jamais
    // correspondre le mauvais fichier à la mauvaise position ; sans lui, chaque nouvelle prise
    // écraserait la précédente au lieu de s'ajouter.
    fun fileFor(context: Context, householdId: String, token: String): File {
        val dir = File(context.filesDir, "photos").apply { mkdirs() }
        return File(dir, "${householdId}_$token.jpg")
    }

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    // Côté le plus long d'une photo de fiche après compression : assez pour lire l'écriture de la
    // fiche papier (≈ 200 points par pouce sur une page A4), environ 10 fois moins lourd qu'une
    // photo brute de l'appareil (3 à 5 Mo).
    private const val MAX_SIDE = 2400
    private const val JPEG_QUALITY = 85

    /**
     * Compresse la photo sur place (JPEG, côté le plus long ≤ [MAX_SIDE]) et applique dans l'image
     * le sens enregistré par l'appareil photo (EXIF) : la photo s'affiche alors dans le même sens
     * sur la tablette et sur le tableau de bord. En cas d'échec, l'original est gardé tel quel.
     */
    fun compress(file: File) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return
            var sample = 1
            while (maxOf(w, h) / (sample * 2) >= MAX_SIDE) sample *= 2
            val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return
            val degrees = when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height))
            val matrix = Matrix().apply {
                if (scale < 1f) postScale(scale, scale)
                if (degrees != 0f) postRotate(degrees)
            }
            val result = if (scale < 1f || degrees != 0f) {
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            } else decoded
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.outputStream().use { result.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            if (result !== decoded) result.recycle()
            decoded.recycle()
            if (tmp.length() == 0L) {
                tmp.delete()
            } else if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            Unit
        }
    }
}
