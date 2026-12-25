package com.lifehub.plugin.playfun.apk

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.lifehub.pluginapi.HostLanJoinRequest
import com.lifehub.pluginapi.HostLanSendRequest
import com.lifehub.pluginapi.HostLanSendResult
import com.lifehub.pluginapi.HostLanStartRequest
import com.lifehub.pluginapi.HostLanStatusResult
import com.lifehub.pluginapi.PluginHostProtocol
import com.lifehub.plugins.playfun.PlayFunLanBridge
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * 通过宿主 ContentProvider 调用 network.lan 的桥接实现。
 *
 * 插件本身不声明网络权限；同一台设备同时安装 debug/release 宿主时优先使用 debug 宿主。
 */
internal class ContentResolverLanBridge(context: Context) : PlayFunLanBridge {

    private val appContext = context.applicationContext
    private val json = PluginHostProtocol.json

    private fun authority(): String {
        val providers = appContext.packageManager.queryIntentContentProviders(
            Intent(PluginHostProtocol.ACTION_PROVIDER),
            PackageManager.MATCH_ALL,
        )
        var debugAuthority: String? = null
        var releaseAuthority: String? = null
        providers.forEach { info ->
            val providerInfo = info.providerInfo ?: return@forEach
            when (providerInfo.packageName) {
                HOST_DEBUG_PACKAGE -> debugAuthority = providerInfo.authority
                HOST_PACKAGE -> releaseAuthority = providerInfo.authority
            }
        }
        return debugAuthority ?: releaseAuthority
            ?: throw IllegalStateException("未找到 LifeHub 宿主 provider")
    }

    private fun call(method: String, argument: String?): String {
        val bundle = appContext.contentResolver.call(
            Uri.parse("content://${authority()}"),
            method,
            argument,
            null,
        ) ?: throw IllegalStateException("宿主无响应：$method")
        if (!bundle.getBoolean(PluginHostProtocol.KEY_OK, false)) {
            throw IllegalStateException(
                bundle.getString(PluginHostProtocol.KEY_ERROR) ?: "宿主拒绝调用：$method",
            )
        }
        return bundle.getString(PluginHostProtocol.KEY_JSON) ?: "{}"
    }

    override fun startHost(roomName: String): HostLanStatusResult {
        val payload = json.encodeToString(HostLanStartRequest(port = 0, roomName = roomName))
        return json.decodeFromString(
            call(PluginHostProtocol.METHOD_LAN_HOST_START, payload),
        )
    }

    override fun stopHost(): HostLanStatusResult = json.decodeFromString(
        call(PluginHostProtocol.METHOD_LAN_HOST_STOP, null),
    )

    override fun join(host: String, port: Int, playerToken: String?): HostLanStatusResult {
        val payload = json.encodeToString(HostLanJoinRequest(host, port, playerToken))
        return json.decodeFromString(
            call(PluginHostProtocol.METHOD_LAN_CLIENT_JOIN, payload),
        )
    }

    override fun leave(): HostLanStatusResult = json.decodeFromString(
        call(PluginHostProtocol.METHOD_LAN_CLIENT_LEAVE, null),
    )

    override fun send(peerId: String?, payloadJson: String): HostLanSendResult {
        val payload = json.encodeToString(HostLanSendRequest(peerId, payloadJson))
        return json.decodeFromString(call(PluginHostProtocol.METHOD_LAN_SEND, payload))
    }

    override fun status(): HostLanStatusResult = json.decodeFromString(
        call(PluginHostProtocol.METHOD_LAN_STATUS, null),
    )

    /** 旧宿主没有 qrScanSupported 方法会返回未知方法错误，据此回退手输。 */
    fun supportsQrScan(): Boolean =
        runCatching { call(PluginHostProtocol.METHOD_QR_SCAN_SUPPORTED, null) }.isSuccess

    private companion object {
        const val HOST_PACKAGE = "com.lifehub.app"
        const val HOST_DEBUG_PACKAGE = "com.lifehub.app.debug"
    }
}
