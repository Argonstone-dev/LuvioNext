/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * RpcImage.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.rpc

/**
 * Modified by Zion Huang
 */
sealed class RpcImage {
    abstract suspend fun resolveImage(resolveExternalImage: suspend (String) -> String?): String?

    class DiscordImage(val image: String) : RpcImage() {
        override suspend fun resolveImage(resolveExternalImage: suspend (String) -> String?): String {
            return if (image.startsWith("http")) image else "mp:$image"
        }
    }

    class ExternalImage(
        val image: String,
        private val fallbackDiscordAsset: String? = null,
    ) : RpcImage() {
        override suspend fun resolveImage(resolveExternalImage: suspend (String) -> String?): String? {
            val asset = ArtworkCache.getOrFetch(image) { resolveExternalImage(image) }
            return when {
                asset != null -> if (asset.startsWith("http") || asset.startsWith("mp:")) asset else "mp:$asset"
                // Discord clients do not render raw https:// URLs in assets.large_image;
                // fall back to a Discord asset key or null (app icon) rather than a broken box.
                else -> fallbackDiscordAsset?.let { if (it.startsWith("http") || it.startsWith("mp:")) it else "mp:$it" }
            }
        }
    }
}
