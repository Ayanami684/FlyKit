package io.github.aiexile.flykit

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceInfoTest {
    @Test fun prefersRetailNameAndLocalizesOnePlus() {
        assertEquals("一加 15T", DeviceInfo.deviceName("一加 15T", "PLZ110", "OnePlus"))
        assertEquals("一加 15T", DeviceInfo.deviceName(null, "PLZ110", "OnePlus"))
        assertEquals("一加 15", DeviceInfo.deviceName("OnePlus 15", "PLK110", "OnePlus"))
        assertEquals("OPPO Find X9", DeviceInfo.deviceName("OPPO Find X9", "MODEL", "OPPO"))
        assertEquals("一加手机", DeviceInfo.deviceName("unknown", "PXX110", "OnePlus"))
    }

    @Test fun recognizesSnapdragonModelsAndVariants() {
        for ((id, expected) in mapOf(
            "SM8850" to "第五代骁龙 8 至尊版",
            "QTI SM8850-AC" to "第五代骁龙 8 至尊版",
            "SM8845" to "第五代骁龙 8",
            "SM8750" to "骁龙 8 至尊版",
            "SM8650" to "第三代骁龙 8",
            "SM8550-AB" to "第二代骁龙 8",
            "sm8350" to "骁龙 888",
            "SM8350-AC" to "骁龙 888+",
            "SM8250-AC" to "骁龙 870",
            "Snapdragon 888" to "骁龙 888",
            "SM9999" to "高通骁龙",
        )) assertEquals(id, expected, ProcessorNames.resolve(listOf(id), "QTI", emptyMap()))
    }

    @Test fun handlesOtherAndMissingProcessors() {
        assertEquals("天玑 9400", ProcessorNames.resolve(listOf("MT6991"), "MediaTek", emptyMap()))
        assertEquals("Tensor G4", ProcessorNames.resolve(listOf("Tensor G4"), "Google", emptyMap()))
        assertEquals("未知处理器", ProcessorNames.resolve(emptyList(), "unknown", emptyMap()))
    }

    @Test fun usesCurrentFirmwareForNewModelsAndVariants() {
        val xml = """
            <settings_device_processor_config>
                <processor model_name="SM8850" name_cn="第五代骁龙&#174;8至尊版移动平台"/>
                <processor model_name="MT6897" name_cn="MediaTek 天玑 8350"/>
                <processor model_name="MT6897_Apex" name_cn="天玑8350 Apex"/>
                <processor model_name="T7300_ACE" name_en="UNISOC T7300 Ace"/>
            </settings_device_processor_config>
        """.trimIndent()
        val table = xml.byteInputStream().use(ProcessorNames::parse)
        fun lookup(vararg models: String) = ProcessorNames.resolve(models.toList(), "unknown", table)
        assertEquals("第五代骁龙 8 至尊版", lookup("SM8850"))
        assertEquals("天玑 8350", lookup("MT6897"))
        assertEquals("天玑 8350 Apex", lookup("MT6897_Apex", "MT6897"))
        assertEquals("UNISOC T7300 Ace", lookup("T7300_ACE"))
        assertEquals("骁龙 888", lookup("SM8350"))
    }
}
