package com.bongiemahn.screenrec

import android.content.Context
import android.net.Uri
import android.provider.MediaStore

data class Rec(
    val id: Long,
    val uri: Uri,
    val name: String,
    val addedSec: Long,
    val size: Long,
    val durationMs: Long
)

object Recordings {
    fun load(ctx: Context): List<Rec> {
        val out = mutableListOf<Rec>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DURATION
        )
        ctx.contentResolver.query(
            collection,
            projection,
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("Movies/ScreenRec/%"),
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val iDate = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                out += Rec(
                    id = id,
                    uri = Uri.withAppendedPath(collection, id.toString()),
                    name = c.getString(iName) ?: "recording.mp4",
                    addedSec = c.getLong(iDate),
                    size = c.getLong(iSize),
                    durationMs = c.getLong(iDur)
                )
            }
        }
        return out
    }

    fun delete(ctx: Context, rec: Rec): Boolean =
        try {
            ctx.contentResolver.delete(rec.uri, null, null) > 0
        } catch (e: Exception) {
            false
        }
}
