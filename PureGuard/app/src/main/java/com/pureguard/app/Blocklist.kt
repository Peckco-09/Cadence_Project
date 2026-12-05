package com.pureguard.app

object Blocklist {
    // Set false if you want reddit.com usable in browsers (the Reddit app still works)
    const val BLOCK_REDDIT_WEB = true

    // Long, unambiguous terms: matched anywhere inside text or a domain
    private val substrings = listOf(
        "porn", "xvideo", "xnxx", "xhamster", "redtube", "youporn", "xxx", "hentai", "onlyfans",
        "redgifs", "brazzers", "chaturbate", "stripchat", "livejasmin", "spankbang", "eporner",
        "fapello", "fapster", "rule34", "nhentai", "camsoda", "bongacams", "myfreecams", "camwhore",
        "camgirl", "motherless", "thothub", "fansly", "manyvids", "clips4sale", "missav", "javhd",
        "sexcam", "sextube", "livesex", "sexchat", "sexting", "nsfw", "gonewild", "tnaflix",
        "porntrex", "hqporner", "cumshot", "creampie", "blowjob", "handjob", "deepthroat",
        "bukkake", "gangbang", "masturbat", "tube8", "xtube", "beeg", "txxx", "hclips", "sunporno",
        "drtuber", "nuvid", "4tube", "sxyprn", "efukt", "bangbros", "realitykings", "naughtyamerica",
        "nubiles", "teamskeet", "adulttime", "scrolller", "imagefap", "coomer", "simpcity",
        "chudai", "blue film", "bf video", "sex video", "xxx video"
    )
    // Short or ambiguous terms: only matched as whole words (so "essex", "milford" are fine)
    private val wordRegex = Regex(
        "\\b(sex|sexy|nude|nudes|naked|topless|boob|boobs|tits|pussy|cock|anal|orgasm|erotic|fetish|" +
        "milf|bdsm|horny|slut|whore|thot|threesome|erome|cam4|camgirls|hookup|nudity|stripper)\\b"
    )
    private val redditWeb = setOf("reddit.com", "www.reddit.com", "old.reddit.com", "new.reddit.com", "m.reddit.com")

    private fun norm(s: String): String = s.lowercase().map {
        when (it) { '0' -> 'o'; '1' -> 'i'; '3' -> 'e'; '4' -> 'a'; '5' -> 's'; '@' -> 'a'; '$' -> 's'; else -> it }
    }.joinToString("")

    private fun hit(s: String): Boolean {
        val raw = s.lowercase()
        val n = norm(raw)
        return substrings.any { raw.contains(it) || n.contains(it) } ||
            wordRegex.containsMatchIn(raw) || wordRegex.containsMatchIn(n)
    }

    fun isBlockedDomain(d: String): Boolean {
        val n = d.lowercase().trimEnd('.')
        if (BLOCK_REDDIT_WEB && n in redditWeb) return true
        return hit(n)
    }

    fun isBlockedText(t: String): Boolean = hit(t)

    fun isBlockedUrl(t: String): Boolean {
        val s = t.lowercase()
        if (hit(s)) return true
        if (s.contains("youtube.com/shorts") || s.contains("instagram.com/reel")) return true
        if (BLOCK_REDDIT_WEB && s.contains("reddit.com")) return true
        return false
    }
}
