package com.prippi.stream

/** Unknown codec/profile is not evidence of incompatibility. No network health writes. */
internal object PlaybackCompatibility {
    @Volatile var decoderTypes: Set<String>? = null
    @Volatile var main10: Boolean? = null
    private val unsupported = linkedSetOf<String>()

    fun missingDecoder(codec: String, requiresMain10: Boolean, types: Set<String>?, supports10: Boolean?): Boolean {
        if (types.isNullOrEmpty()) return false
        return when (codec) {
            "hevc" -> ("video/hevc" !in types && "video/dolby-vision" !in types) ||
                (requiresMain10 && supports10 == false)
            "avc" -> "video/avc" !in types
            "av1" -> "video/av01" !in types
            else -> false
        }
    }

    private fun key(uri: String): String? {
        val id = TorrentSourcePolicy.sourceId(uri) ?: return null
        return runCatching {
            id + listOf("prippi_s","prippi_e","prippi_file").joinToString(":") {
                TorrentStreamPolicy.queryValues(uri,it).lastOrNull().orEmpty()
            }
        }.getOrNull()
    }

    @Synchronized fun remember(uri: String) {
        val id = key(uri) ?: return
        unsupported.add(id)
        if (unsupported.size > 128) unsupported.remove(unsupported.first())
    }

    @Synchronized fun incompatible(request: PlaybackRequest): Boolean =
        request.manifest == "torrent" && (key(request.url) in unsupported ||
            missingDecoder(request.videoCodec, request.requiresMain10, decoderTypes, main10))
}
