/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.audio

import android.content.Context
import android.os.Bundle

/** Per-app assignments owned and applied by XiaomiDolby's optional profile service. */
object DolbyProfileClient {
    const val PROFILE_DEFAULT = -1
    private val XIAOMI_OPTIONS = listOf(
        "Dynamic" to DolbyBridge.PROFILE_DYNAMIC,
        "Movie" to DolbyBridge.PROFILE_MOVIE,
        "Music" to DolbyBridge.PROFILE_MUSIC,
        "Voice" to DolbyBridge.PROFILE_VOICE,
        "Custom" to DolbyBridge.PROFILE_CUSTOM,
    )
    private val LUNARIS_OPTIONS = listOf(
        "Dynamic" to DolbyBridge.PROFILE_DYNAMIC,
        "Movie" to DolbyBridge.PROFILE_MOVIE,
        "Music" to DolbyBridge.PROFILE_MUSIC,
        "Game" to DolbyBridge.PROFILE_GAME,
    )

    fun optionsFor(backend: DolbyBridge.Backend): List<Pair<String, Int>> =
        if (backend == DolbyBridge.Backend.LUNARIS) LUNARIS_OPTIONS else XIAOMI_OPTIONS

    data class Assignment(
        val profile: Int = PROFILE_DEFAULT,
        val monitoringEnabled: Boolean = false,
        val gameProfile: Int = PROFILE_DEFAULT,
        val isGame: Boolean = false,
    ) {
        val effectiveProfile: Int
            get() = if (profile == PROFILE_DEFAULT && isGame) gameProfile else profile
    }

    fun getProfile(context: Context, pkg: String): Assignment {
        if (DolbyBridge.backend(context) != DolbyBridge.Backend.XIAOMI) return Assignment()
        val reply = DolbyBridge.call(context, "get_app_profile", pkg) ?: return Assignment()
        return Assignment(
            profile = reply.getInt("profile", PROFILE_DEFAULT),
            monitoringEnabled = reply.getBoolean("app_profiles_enabled"),
            gameProfile = reply.getInt("game_profile", PROFILE_DEFAULT),
            isGame = reply.containsKey("game_profile") && reply.getBoolean("is_game"),
        )
    }

    fun setProfile(
        context: Context,
        pkg: String,
        profile: Int,
        forGames: Boolean = false,
    ): Assignment {
        if (DolbyBridge.backend(context) != DolbyBridge.Backend.XIAOMI) return Assignment()
        DolbyBridge.call(context, if (forGames) "set_game_profile" else "set_app_profile", pkg,
            Bundle().apply { putInt("profile", profile) })
        return getProfile(context, pkg)
    }
}
