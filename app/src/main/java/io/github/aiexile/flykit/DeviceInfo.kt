package io.github.aiexile.flykit

import android.content.ContentResolver
import android.os.Build
import android.provider.Settings
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class DeviceInfo(val name: String, val processor: String) {
    companion object {
        // ColorOS supplies the retail name separately from Build.MODEL.
        private val marketName by lazy {
            sequenceOf(
                "ro.vendor.oplus.market.name", "ro.vendor.oplus.market.enname",
                "ro.oppo.market.name", "ro.product.marketname",
            ).map(::property).firstOrNull { it.usable() && !it.equals(Build.MODEL, true) }
        }

        private val processorName by lazy {
            // The vendor property can distinguish multiple products sharing a base SoC.
            val models = listOf(
                property("ro.product.oplus.cpuinfo"), property("ro.vendor.soc.model.part_name"), Build.SOC_MODEL,
            ).filter { it.usable() }.distinct()
            ProcessorNames.resolve(models, Build.SOC_MANUFACTURER, ProcessorNames.firmwareNames())
        }

        suspend fun read(resolver: ContentResolver): DeviceInfo = withContext(Dispatchers.IO) {
            val name = marketName ?: runCatching {
                Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME)
            }.getOrNull()
            DeviceInfo(deviceName(name, Build.MODEL, Build.BRAND), processorName)
        }

        private fun property(key: String): String = try {
            val process = ProcessBuilder("/system/bin/getprop", key).start()
            try {
                if (process.waitFor(500, TimeUnit.MILLISECONDS) && process.exitValue() == 0) {
                    process.inputStream.bufferedReader().use { it.readLine().orEmpty().trim() }
                } else ""
            } finally {
                process.destroy()
            }
        } catch (_: IOException) {
            ""
        } catch (_: SecurityException) {
            ""
        }

        private fun String.usable() = isNotBlank() && !equals("unknown", true)

        internal fun deviceName(market: String?, model: String, brand: String): String {
            val name = market?.trim()?.takeIf { it.usable() && !it.equals(model, true) }
                ?: when {
                    model.equals("PLZ110", true) -> "一加 15T"
                    model.usable() && ' ' in model -> model
                    brand.equals("OnePlus", true) -> "一加手机"
                    brand.usable() -> "$brand 手机"
                    else -> "未知设备"
                }
            return name.replaceFirst(Regex("""^OnePlus\s*""", RegexOption.IGNORE_CASE), "一加 ")
        }
    }
}
