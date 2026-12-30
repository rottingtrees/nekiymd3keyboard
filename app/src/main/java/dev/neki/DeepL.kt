package dev.neki

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

internal val onlineBuild get() = BuildConfig.BUILD_TYPE == "online" || BuildConfig.BUILD_TYPE == "arm64"

private object Token {
    private const val alias = "neki.deepl"
    private fun file(ctx: Context) = AtomicFile(File(ctx.noBackupFilesDir,"deepl.bin"))
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @Synchronized fun save(ctx: Context,value: String) {
        val target = file(ctx)
        if (value.isEmpty()) {
            target.delete()
            keys().deleteEntry(alias)
            return
        }
        val key = keys().getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        val bytes = cipher.iv + cipher.doFinal(value.toByteArray())
        val stream = target.startWrite()
        try {
            stream.write(bytes)
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
    }

    @Synchronized fun read(ctx: Context): String? {
        val key = keys().getKey(alias,null) ?: return null
        val bytes = file(ctx).readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
        return cipher.doFinal(bytes,12,bytes.size-12).decodeToString()
    }
}

internal class TranslationError(message: String): Exception(message)

internal object DeepL {
    fun endpoint(key: String) = if (key.endsWith(":fx")) "https://api-free.deepl.com/v2/translate"
        else "https://api.deepl.com/v2/translate"

    fun payload(pair: Direction,text: String): ByteArray {
        if (pair.from !in deepLanguages || pair.to !in deepLanguages || pair.from == pair.to)
            throw TranslationError("Для этой пары используйте системный перевод")
        val body = JSONObject().put("text",JSONArray().put(text))
            .put("source_lang",pair.from.uppercase())
            .put("target_lang",when (pair.to) { "en" -> "EN-US"; "pt" -> "PT-PT"; else -> pair.to.uppercase() })
            .toString().toByteArray()
        if (body.size > 128*1024) throw TranslationError("Разделите текст на части. Лимит запроса DeepL — 128 КиБ.")
        return body
    }

    fun parse(status: Int,body: String): String {
        if (status != 200) throw TranslationError(when (status) {
            401,403 -> "Проверьте API-ключ DeepL"
            429 -> "Слишком много запросов. Попробуйте позже."
            456 -> "Квота DeepL исчерпана"
            400 -> "DeepL не принял текст или языковую пару"
            else -> "Ошибка DeepL ($status)"
        })
        return JSONObject(body).getJSONArray("translations").getJSONObject(0).getString("text")
    }

    suspend fun translate(ctx: Context,pair: Direction,text: String): String = withContext(Dispatchers.IO) {
        check(onlineBuild)
        val bytes = payload(pair,text)
        val token = runCatching { Token.read(ctx) }.getOrNull()
            ?: throw TranslationError("Добавьте ключ в разделе «Ввод → DeepL»")
        val connection = URL(endpoint(token)).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 6000
            connection.readTimeout = 10000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.setRequestProperty("Authorization","DeepL-Auth-Key $token")
            connection.setRequestProperty("Content-Type","application/json")
            ensureActive()
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val response = if (status == 200) connection.inputStream.bufferedReader().use { it.readText() } else ""
            parse(status,response)
        } finally {
            connection.disconnect()
        }
    }
}

@Composable
internal fun Editor.DeepLSettings() {
    var visible by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(File(ctx.noBackupFilesDir,"deepl.bin").exists()) }
    var busy by remember { mutableStateOf(false) }
    fun update(value: String) {
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { Token.save(ctx,value) }
                saved = value.isNotEmpty()
                visible = false
                message(if (saved) "Ключ сохранён" else "Ключ удалён")
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message("Не удалось изменить ключ")
            } finally { busy = false }
        }
    }
    SectionTitle("DeepL")
    Note("Только кнопка «Отправить в DeepL» передаёт фразу и языковую пару сервису. Действуют квоты и тарифы вашего API-ключа.")
    Row {
        TextButton({ visible = true },enabled = !busy) { Text(if (saved) "Заменить ключ" else "Добавить API-ключ") }
        if (saved) TextButton({ update("") },enabled = !busy) { Text("Удалить ключ") }
    }
    if (visible) {
        var key by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { if (!busy) visible = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text("DeepL API Free или Pro") },
            text = {
                Column {
                    Text("Ключ хранится на устройстве. При копировании ключа удалите его из истории буфера.")
                    OutlinedTextField(key,{ key = it.trim() },singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(),label = { Text("API-ключ") })
                }
            },
            confirmButton = {
                TextButton({ update(key) },enabled = !busy && key.length in 8..512 && key.all { it.code in 33..126 }) {
                    Text("Сохранить")
                }
            },
            dismissButton = { TextButton({ visible = false },enabled = !busy) { Text("Отмена") } })
    }
}
