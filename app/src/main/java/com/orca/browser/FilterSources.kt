package com.orca.browser

object FilterSources {

    data class Source(
        val name: String,
        val fileName: String,
        val url: String,
        val minSizeBytes: Long
    )

    // Note: .github/workflows/build.yml ("Download filter lists") uses these exact URLs;
    // both files must be updated together.
    val ALL: List<Source> = listOf(
        Source(
            name = "EasyList",
            fileName = "easylist.txt",
            url = "https://easylist.to/easylist/easylist.txt",
            minSizeBytes = 100L * 1024L
        ),
        Source(
            name = "EasyPrivacy",
            fileName = "easyprivacy.txt",
            url = "https://easylist.to/easylist/easyprivacy.txt",
            minSizeBytes = 100L * 1024L
        ),
        Source(
            name = "uBO Unbreak",
            fileName = "ubo-unbreak.txt",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/unbreak.txt",
            minSizeBytes = 1L * 1024L
        ),
        Source(
            name = "Fanboy Cookie Monster",
            fileName = "cookies.txt",
            url = "https://secure.fanboy.co.nz/fanboy-cookiemonster.txt",
            minSizeBytes = 1L * 1024L
        )
    )
}
