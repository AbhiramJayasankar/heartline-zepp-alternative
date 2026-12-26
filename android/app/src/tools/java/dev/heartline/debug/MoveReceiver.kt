package dev.heartline.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import android.util.Log
import dev.heartline.data.KeyStore
import dev.heartline.data.SecretStore
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Debug builds only: moves the watch key and the Zepp sign-in to another phone of the owner's. Both are stored under
 * keys that never leave the phone's own keystore, so their files are useless elsewhere. `--es do pack` writes them to
 * files/move.bin under the one-time key in files/move.key (32 bytes, put there through run-as), `--es do unpack` reads
 * them back on the new phone. The values are never logged. Both files are deleted once unpacked.
 */
class MoveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getStringExtra("do")) {
            // The app's folder back to private: files put in through run-as can leave it open, and run-as then refuses it.
            "tidy" -> { android.system.Os.chmod(context.dataDir.path, "700".toInt(8)); Log.i(TAG, "tidied"); return }
            // Leaves the watch to the other phone until the owner takes it back in the app.
            "leave" -> { dev.heartline.service.LinkPause.set(context, System.currentTimeMillis() + 3650L * 86_400_000); Log.i(TAG, "left"); return }
        }
        val key = File(context.filesDir, "move.key"); val box = File(context.filesDir, "move.bin")
        try {
            val with = SecretKeySpec(key.readBytes().also { require(it.size == 32) { "move.key must be 32 bytes" } }, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            when (intent.getStringExtra("do")) {
                "pack" -> {
                    val all = JSONObject()
                    KeyStore(context).load()?.let { all.put("watch", Base64.encodeToString(it, Base64.NO_WRAP)) }
                    SecretStore(context, "zepp").load()?.let { all.put("zepp", it) }
                    val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
                    cipher.init(Cipher.ENCRYPT_MODE, with, GCMParameterSpec(128, iv))
                    box.writeBytes(iv + cipher.doFinal(all.toString().toByteArray()))
                    key.delete()
                    Log.i(TAG, "packed ${all.keys().asSequence().toList()}")
                }
                "unpack" -> {
                    val bytes = box.readBytes()
                    cipher.init(Cipher.DECRYPT_MODE, with, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                    val all = JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size))))
                    if (all.has("watch")) KeyStore(context).save(Base64.decode(all.getString("watch"), Base64.NO_WRAP))
                    if (all.has("zepp")) SecretStore(context, "zepp").save(all.getString("zepp"))
                    box.delete(); key.delete()
                    Log.i(TAG, "unpacked ${all.keys().asSequence().toList()}, watch key reads back: ${KeyStore(context).load() != null}")
                }
                else -> Log.w(TAG, "pack or unpack?")
            }
        } catch (e: Exception) { Log.w(TAG, "failed: ${e.javaClass.simpleName}") }
    }
    private companion object { const val TAG = "Move" }
}
