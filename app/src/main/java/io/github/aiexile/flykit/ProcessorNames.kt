package io.github.aiexile.flykit

import java.io.File
import java.io.InputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

internal object ProcessorNames {
    // ColorOS Settings ships its own model-specific names, including regional variants.
    fun firmwareNames(): Map<String, String> {
        for (partition in listOf("/my_stock", "/my_product", "/product")) {
            val file = File(partition, "etc/extension/config_processor_com.android.settings.xml")
            val names = runCatching { file.inputStream().use(::parse) }.getOrNull()
            if (!names.isNullOrEmpty()) return names
        }
        return emptyMap()
    }

    fun parse(input: InputStream): Map<String, String> {
        val names = mutableMapOf<String, String>()
        SAXParserFactory.newInstance().newSAXParser().parse(input, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                if (qName != "processor" && localName != "processor") return
                val model = attrs.getValue("model_name")?.trim()?.uppercase() ?: return
                val name = attrs.getValue("name_cn")?.takeIf { it.isNotBlank() }
                    ?: attrs.getValue("name_en") ?: return
                if (model.isNotBlank() && name.isNotBlank()) names[model] = name
            }
        })
        return names
    }

    private fun displayName(name: String) = name
        .replace("\\n", " ")
        .replace(Regex("[®™]|移动平台|八核|旗舰5G生成式 AI 移动芯片|Mobile Platform|Octa-core"), "")
        .replace(Regex("""\s*\((?:SM|MT)\d[^)]*\)"""), "")
        .replace(Regex("""(?i)^(?:MediaTek|Qualcomm|QTI|高通|联发科)\s*"""), "")
        .replace("Dimensity", "天玑", ignoreCase = true)
        .replace("Snapdragon", "骁龙", ignoreCase = true)
        .replace(Regex("""(骁龙|天玑|曦力)(?=\w)"""), "$1 ")
        .replace(Regex("""(\d)(超级至尊版|至尊版)"""), "$1 $2")
        .replace(Regex("""\s+"""), " ").trim()

    fun resolve(models: List<String>, manufacturer: String, firmware: Map<String, String>): String {
        val keys = models.map { it.trim().uppercase().removePrefix("QTI ").removePrefix("QUALCOMM ") }
        // Prefer exact variants such as MT6989T and SM8350-AC over the base model.
        for (key in keys) {
            firmware[key]?.let { return displayName(it) }
            fallback[key]?.let { return it }
        }
        for (key in keys) {
            val base = Regex("""^(?:SM|MT)\d{4}""").find(key)?.value ?: continue
            firmware[base]?.let { return displayName(it) }
            fallback[base]?.let { return it }
        }
        val readable = models.firstOrNull {
            it.contains(Regex("(?i)Snapdragon|Dimensity|Helio|Exynos|Tensor|Kirin|骁龙|天玑|麒麟|展锐|UNISOC"))
        }
        return when {
            readable != null -> displayName(readable)
            keys.any { it.startsWith("SM") } || manufacturer.uppercase() in setOf("QTI", "QUALCOMM") -> "高通骁龙"
            keys.any { it.startsWith("MT") } || manufacturer.equals("MediaTek", true) -> "联发科"
            else -> "未知处理器"
        }
    }

    // Older chips and ROMs without the ColorOS table.
    private val fallback = mapOf(
        "SM8850" to "第五代骁龙 8 至尊版",
        "SM8845" to "第五代骁龙 8",
        "SM8750" to "骁龙 8 至尊版",
        "SM8735" to "第四代骁龙 8s",
        "SM8650" to "第三代骁龙 8",
        "SM8635" to "第三代骁龙 8s",
        "SM8550" to "第二代骁龙 8",
        "SM8475" to "第一代骁龙 8+",
        "SM8450" to "第一代骁龙 8",
        "SM8350-AC" to "骁龙 888+",
        "SM8350" to "骁龙 888",
        "SM8250-AC" to "骁龙 870",
        "SM8250-AB" to "骁龙 865+",
        "SM8250" to "骁龙 865",
        "SM8150-AC" to "骁龙 855+",
        "SM8150" to "骁龙 855",
        "SDM845" to "骁龙 845",
        "SM7750" to "第四代骁龙 7",
        "SM7675" to "第三代骁龙 7+",
        "SM7635" to "第三代骁龙 7s",
        "SM7550" to "第三代骁龙 7",
        "SM7475" to "第二代骁龙 7+",
        "SM7450" to "第一代骁龙 7",
        "SM7435" to "第二代骁龙 7s",
        "SM7325" to "骁龙 778G",
        "SM7250" to "骁龙 765G",
        "SM6450" to "第一代骁龙 6",
        "SM6375" to "骁龙 695",
        "SM6225" to "骁龙 680",
        "MT6993" to "天玑 9500",
        "MT6991T" to "天玑 9400+",
        "MT6991" to "天玑 9400",
        "MT6989T" to "天玑 9300+",
        "MT6989" to "天玑 9300",
        "MT6985T" to "天玑 9200+",
        "MT6985" to "天玑 9200",
        "MT6983" to "天玑 9000",
        "MT6899" to "天玑 8400",
        "MT6897" to "天玑 8300",
        "MT6896" to "天玑 8200",
        "MT6895" to "天玑 8100",
        "MT6893" to "天玑 1200",
        "MT6878" to "天玑 7300",
    )
}
