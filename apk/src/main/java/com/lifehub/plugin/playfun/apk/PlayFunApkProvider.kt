package com.lifehub.plugin.playfun.apk

import android.content.Context
import com.lifehub.app.plugin.runtime.PluginModule
import com.lifehub.plugin.apkkit.BasePluginApkProvider
import com.lifehub.pluginapi.PluginLanEventRequest
import com.lifehub.pluginapi.PluginLanEventResponse
import com.lifehub.plugins.playfun.PlayFunLan
import com.lifehub.plugins.playfun.PlayFunPlugin
import com.lifehub.plugins.playfun.PlayFunRuntime

/** 玩趣 APK 插件的 Binder 入口（基于 SDK [BasePluginApkProvider] 统一壳层）。 */
class PlayFunApkProvider : BasePluginApkProvider<PlayFunApkStorage>() {

    override val pluginModule: PluginModule = PlayFunPlugin

    override val isDebugBuild: Boolean = BuildConfig.DEBUG

    override val protocolVersion: Int = 2

    override fun createStorage(appContext: Context): PlayFunApkStorage = PlayFunApkStorage(appContext)

    override fun onProviderCreated(appContext: Context) {
        val bridge = ContentResolverLanBridge(appContext)
        PlayFunRuntime.lan = bridge
        PlayFunRuntime.qrScanSupported = bridge::supportsQrScan
    }

    override fun onHandleLanEvent(request: PluginLanEventRequest): PluginLanEventResponse =
        PlayFunLan.handleEvent(storage, request)
}
