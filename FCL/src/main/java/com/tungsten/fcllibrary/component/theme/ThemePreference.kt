package com.tungsten.fcllibrary.component.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/** 主题持久化数据（DataStore，替代原 SharedPreferences("theme")） */
@OptIn(kotlinx.serialization.InternalSerializationApi::class)
@Serializable
data class ThemePreference(
    // 枫叶 Java 默认主题：深蓝玻璃卡片 + 浅色文字（docs/设计-界面方向.md），默认强制深色模式
    val color: Int = MAPLE_COLOR,
    val colorDark: Int = MAPLE_COLOR,
    val color2: Int = MAPLE_TEXT,
    val color2Dark: Int = MAPLE_TEXT,
    val fullscreen: Boolean = false,
    val closeSkinModel: Boolean = false,
    val animationSpeed: Int = 8,
    /** 派生色（ltColor/dkColor）透明度，0 完全透明 ~ 255 完全不透明，独立于主要主题色的 alpha */
    val colorAlpha: Int = 255
)

/** 卡片/控件底：#10142C，90% 不透明 */
const val MAPLE_COLOR: Int = 0xE610142C.toInt()
const val MAPLE_TEXT: Int = 0xFFF3F4F8.toInt()
/** 上游 FCL 默认主题色：玩家没改过时升级到枫叶默认主题 */
const val FCL_OLD_COLOR: Int = 0xFF7797CF.toInt()
const val FCL_OLD_COLOR_DARK: Int = 0xFF4E77C1.toInt()

val Context.themeDataStore: DataStore<ThemePreference> by dataStore(
    fileName = "theme.json",
    serializer = ThemePreferenceSerializer
)

object ThemePreferenceSerializer : Serializer<ThemePreference> {
    override val defaultValue: ThemePreference = ThemePreference()

    override suspend fun readFrom(input: InputStream): ThemePreference {
        return try {
            Json.decodeFromString<ThemePreference>(input.readBytes().decodeToString())
        } catch (_: SerializationException) {
            defaultValue
        }
    }

    override suspend fun writeTo(t: ThemePreference, output: OutputStream) {
        withContext(Dispatchers.IO) {
            output.write(Json.encodeToString(t).encodeToByteArray())
        }
    }
}
