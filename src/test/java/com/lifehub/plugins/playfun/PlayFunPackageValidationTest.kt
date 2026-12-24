package com.lifehub.plugins.playfun

import com.lifehub.devharness.PluginPackageValidator
import com.lifehub.pluginapi.HostInfo
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 包自检：用与宿主同款的 dev-harness 校验 manifest、6 个页面 schema 与 v1/v2 双轨语义一致性。
 */
class PlayFunPackageValidationTest {

    @Test
    fun manifestAndPagesPassHostValidator() {
        val validator = PluginPackageValidator(
            hostInfo = HostInfo(
                versionCode = SELF_CHECK_HOST_VERSION_CODE,
                versionName = "playfun-self-check",
            ),
        )
        val report = validator.validate(File("src/main/assets/plugins"))

        assertTrue(report.errors.toString(), report.errors.isEmpty())
        assertTrue(report.packages.any { it.pluginId == PlayFunPlugin.PLUGIN_ID })
    }

    private companion object {
        const val SELF_CHECK_HOST_VERSION_CODE = 99
    }
}
