package com.yasin.assistant.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/** 1.21.0: saves the home design as a small JSON file in the app's private folder. */
object DesignStore {
    private const val FILE = "aether_design.json"

    fun load(context: Context): DesignConfig = try {
        val f = File(context.filesDir, FILE)
        if (f.exists()) DesignSanitizer.fromJson(f.readText()) else DesignConfig()
    } catch (e: Exception) {
        DesignConfig()
    }

    fun save(context: Context, c: DesignConfig): Boolean = try {
        File(context.filesDir, FILE).writeText(DesignSanitizer.toJson(c))
        true
    } catch (e: Exception) {
        false
    }

    /** 1.21.0: loads a picked image (content:// URI) at a small size. Null on any error. */
    fun loadBitmap(context: Context, uriStr: String, maxDim: Int = 720): Bitmap? = try {
        if (uriStr.isBlank()) null else {
            val uri = Uri.parse(uriStr)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
                var sample = 1
                while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            }
        }
    } catch (e: Exception) { null } catch (o: OutOfMemoryError) { null }
}
