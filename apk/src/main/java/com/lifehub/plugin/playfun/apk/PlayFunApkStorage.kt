package com.lifehub.plugin.playfun.apk

import android.content.Context
import com.lifehub.plugin.apkkit.BasePluginApkStorage
import com.lifehub.plugins.playfun.PlayFunPlugin

/** 玩趣 APK 插件私有 SQLite 存储（复用 SDK [BasePluginApkStorage]，内置 WAL 与快照缓存）。 */
class PlayFunApkStorage(context: Context) : BasePluginApkStorage(
    context = context,
    databaseName = DATABASE_NAME,
    pluginId = PlayFunPlugin.PLUGIN_ID,
    dataSchemaVersion = DATA_SCHEMA_VERSION,
) {
    companion object {
        const val DATA_SCHEMA_VERSION: Int = 1
        private const val DATABASE_NAME = "lifehub_playfun_plugin.db"
    }
}
