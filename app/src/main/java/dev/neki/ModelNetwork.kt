package dev.neki

import android.app.DownloadManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

internal data class ModelProgress(val stage: String, val bytes: Long = 0, val total: Long = -1) {
    val fraction get() = if (total > 0 && bytes >= 0) (bytes.toFloat()/total).coerceIn(0f,1f) else null
}

internal fun downloadStage(status: Int, reason: Int): String = when (status) {
    DownloadManager.STATUS_PENDING -> "В очереди"
    DownloadManager.STATUS_RUNNING -> "Получение файла"
    DownloadManager.STATUS_PAUSED -> when (reason) {
        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Android ждёт Wi-Fi для большого файла. Проверьте лимит загрузок и тарификацию сети."
        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Android ждёт сеть"
        DownloadManager.PAUSED_WAITING_TO_RETRY -> "Android ждёт повторной попытки"
        else -> "Пауза Android ($reason)"
    }
    else -> "Проверка пакета"
}

// The SDK does not expose the DownloadManager ID. Show app-scoped active rows
// only when unambiguous. Never access file names, URLs or request contents.
internal fun Context.modelProgress(): ModelProgress {
    val query = DownloadManager.Query().setFilterByStatus(
        DownloadManager.STATUS_RUNNING or DownloadManager.STATUS_PENDING or DownloadManager.STATUS_PAUSED)
    return try {
        getSystemService(DownloadManager::class.java)?.query(query)?.use { c ->
            if (c.count > 1) return ModelProgress("Несколько загрузок в Android")
            if (!c.moveToFirst()) return ModelProgress("ML Kit · подготовка или проверка файла")
            fun number(column: String) = c.getLong(c.getColumnIndexOrThrow(column))
            ModelProgress(downloadStage(number(DownloadManager.COLUMN_STATUS).toInt(),number(DownloadManager.COLUMN_REASON).toInt()),
                number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
        } ?: ModelProgress("Диспетчер загрузок недоступен")
    } catch (_: RuntimeException) { ModelProgress("Статус загрузки недоступен") }
}

// Report only coarse capabilities of Android's default network.
internal fun Context.modelNetwork(): String {
    return try {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return "Сеть неизвестна"
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "Нет активной сети"
        val transport = listOfNotNull(
            "Wi-Fi".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) },
            "Мобильная".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) },
            "VPN".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
        ).joinToString(" + ").ifEmpty { "Другая сеть" }
        val cost = if (cm.isActiveNetworkMetered) "лимитная" else "без лимита"
        val access = if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            "интернет подтверждён" else "интернет не подтверждён"
        "$transport · $cost · $access"
    } catch (_: RuntimeException) { "Статус сети недоступен" }
}
