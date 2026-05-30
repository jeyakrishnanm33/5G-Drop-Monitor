package com.fivegguard.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

object AudioFileManager {
    
    private const val DROP_SOUND_FILENAME = "custom_drop_sound.mp3"
    private const val RECOVERY_SOUND_FILENAME = "custom_recovery_sound.mp3"
    
    fun saveCustomSound(context: Context, sourceUri: Uri, type: String): String? {
        try {
            val contentResolver = context.contentResolver
            val inputStream = contentResolver.openInputStream(sourceUri) ?: return null
            
            val fileName = when (type) {
                "drop" -> DROP_SOUND_FILENAME
                "recovery" -> RECOVERY_SOUND_FILENAME
                else -> return null
            }
            
            val destFile = File(context.filesDir, fileName)
            
            if (destFile.exists()) {
                destFile.delete()
            }
            
            FileOutputStream(destFile).use { outputStream ->
                inputStream.copyTo(outputStream)
            }
            inputStream.close()
            
            return Uri.fromFile(destFile).toString()
            
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }
    
    fun getCustomSoundUri(context: Context, type: String): Uri? {
        val fileName = when (type) {
            "drop" -> DROP_SOUND_FILENAME
            "recovery" -> RECOVERY_SOUND_FILENAME
            else -> return null
        }
        
        val file = File(context.filesDir, fileName)
        return if (file.exists()) Uri.fromFile(file) else null
    }
    
    fun deleteCustomSounds(context: Context) {
        try {
            File(context.filesDir, DROP_SOUND_FILENAME).delete()
            File(context.filesDir, RECOVERY_SOUND_FILENAME).delete()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}