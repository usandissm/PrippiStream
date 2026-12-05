package com.prippi.stream

/** Arithmetic shared by the disk gate and unit tests. No native library required. */
object TorrentStreamPolicy {
    const val MAX_FILE_BYTES = 12L * 1024 * 1024 * 1024
    const val FREE_RESERVE_BYTES = 2L * 1024 * 1024 * 1024
    const val READ_AHEAD_BYTES = 16L * 1024 * 1024
    const val PIECE_TIMEOUT_MS = 25_000L

    fun pieces(offset: Long, length: Long, pieceLength: Int): IntRange {
        require(offset >= 0 && length > 0 && pieceLength > 0)
        val end = Math.addExact(offset, length - 1)
        require(end / pieceLength <= Int.MAX_VALUE)
        return (offset / pieceLength).toInt()..(end / pieceLength).toInt()
    }

    fun checkCapacity(fileBytes: Long, freeBytes: Long) {
        require(fileBytes in 1..MAX_FILE_BYTES) { "File oltre il limite cache torrent di 12 GiB" }
        require(freeBytes >= fileBytes + FREE_RESERVE_BYTES) {
            "Spazio insufficiente: servono il file selezionato e 2 GiB di riserva"
        }
    }

    fun isVideo(path: String) = path.substringAfterLast('.', "").lowercase() in
        setOf("mkv", "mp4", "webm", "avi", "m4v", "mov", "ts") &&
        !Regex("(?:^|[/_. -])(?:sample|trailer)(?:[/_. -]|$)", RegexOption.IGNORE_CASE).containsMatchIn(path)

    fun episodeMatches(path:String,season:Int,episode:Int):Boolean {
        if(season<0 || episode<1)return false
        val name=path.substringAfterLast('/').substringAfterLast('\\')
        val matches=Regex("(?<![a-z0-9])(?:S(\\d{1,2})E(\\d{1,3})|(\\d{1,2})x(\\d{1,3}))(?![0-9])",RegexOption.IGNORE_CASE).findAll(name).toList()
        val match=matches.singleOrNull() ?: return false
        // A joined episode/range is one file with no known chapter boundary.
        if(Regex("^(?:E\\d|[-_]E?\\d)",RegexOption.IGNORE_CASE).containsMatchIn(name.substring(match.range.last+1)))return false
        return (match.groupValues[1].ifBlank{match.groupValues[3]}).toInt()==season &&
            (match.groupValues[2].ifBlank{match.groupValues[4]}).toInt()==episode
    }

    // Android Uri considers magnet: opaque and getQueryParameter throws on it.
    // Only decode our own exact keys; never treat tracker URLs as local controls.
    fun queryValues(source:String,key:String):List<String> = source.substringAfter('?',"")
        .split('&').filter{it.substringBefore('=')==key}
        .map{java.net.URLDecoder.decode(it.substringAfter('=',""),"UTF-8")}
}
