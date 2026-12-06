package com.vertex.dm.core.common.util

/**
 * Registrable domain (eTLD+1) for a hostname: the label a site owner
 * actually registered, one label above the public suffix.
 *
 * Why this exists: a file host often 302s to its own CDN on a different
 * host (`dl.example.com` → `cdn.example.com`). Credentials must survive
 * that hop — the CDN is the same owner — but must never leak to a
 * different owner (`evil.example.net`) or across an https→http downgrade.
 * Raw host equality is too strict (breaks the CDN case); comparing only
 * the last two labels is too lax (`evil.co.uk` and `victim.co.uk` would
 * look like one owner). eTLD+1 is the middle ground.
 *
 * The suffix list is a curated subset of the well-known two-label public
 * suffixes (country-code second levels plus user-content hosts). An
 * unknown suffix falls back to the last two labels, so an obscure
 * multi-label suffix not listed here (e.g. `*.kawasaki.jp`) is a known
 * residual risk: extend the list if a new case appears, and never treat
 * this as a replacement for the per-hop public-host check.
 */
object RegistrableDomain {

    fun of(host: String): String {
        val normalized = host.trim().trimEnd('.').lowercase()
        if (normalized.isEmpty()) return normalized
        if (isIpLiteral(normalized)) return normalized
        val labels = normalized.split('.')
        if (labels.size < 2) return normalized
        val twoLabel = labels.takeLast(2).joinToString(".")
        if (twoLabel in TWO_LABEL_SUFFIXES && labels.size >= 3) {
            return labels.takeLast(3).joinToString(".")
        }
        return twoLabel
    }

    fun sameRegistrableDomain(a: String, b: String): Boolean = of(a) == of(b)

    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true
        return host.all { it.isDigit() || it == '.' }
    }

    // Two-label suffixes under which registrations happen at the third
    // level. Erring on the side of listing a suffix only over-strips
    // credentials (a same-owner hop loses them); omitting a real suffix
    // would leak them, so doubtful entries stay in.
    private val TWO_LABEL_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk", "net.uk", "sch.uk",
        "nhs.uk", "police.uk",
        "co.jp", "ne.jp", "or.jp", "ac.jp", "go.jp", "ed.jp", "gr.jp",
        "co.kr", "or.kr", "ne.kr", "ac.kr", "go.kr",
        "com.au", "net.au", "org.au", "edu.au", "gov.au", "asn.au", "id.au",
        "com.br", "net.br", "org.br", "gov.br", "edu.br",
        "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn",
        "com.tw", "net.tw", "org.tw", "edu.tw", "gov.tw",
        "com.hk", "net.hk", "org.hk", "edu.hk", "gov.hk",
        "com.sg", "net.sg", "org.sg", "edu.sg", "gov.sg",
        "co.nz", "net.nz", "org.nz", "ac.nz", "govt.nz", "school.nz",
        "co.za", "net.za", "org.za", "ac.za", "gov.za",
        "com.mx", "net.mx", "org.mx", "edu.mx", "gob.mx",
        "com.ar", "net.ar", "org.ar", "edu.ar", "gov.ar",
        "com.pl", "net.pl", "org.pl", "edu.pl",
        "com.tr", "net.tr", "org.tr", "edu.tr", "gov.tr",
        "com.ua", "net.ua", "org.ua", "edu.ua",
        "co.in", "net.in", "org.in", "ac.in", "gov.in", "edu.in",
        "co.id", "or.id", "ac.id", "go.id",
        "com.ph", "net.ph", "org.ph",
        "com.vn", "net.vn", "org.vn", "edu.vn",
        "com.my", "net.my", "org.my", "edu.my",
        "com.eg", "net.eg", "org.eg", "edu.eg",
        "co.il", "org.il", "ac.il", "gov.il",
        "com.sa", "net.sa", "org.sa", "edu.sa",
        "com.ng", "net.ng", "org.ng", "edu.ng",
        "com.pk", "net.pk", "org.pk", "edu.pk",
        "com.bd", "net.bd", "org.bd",
        "com.np", "net.np", "org.np",
        "com.mm", "net.mm", "org.mm",
        "com.kh", "net.kh", "org.kh",
        "com.lb", "net.lb", "org.lb",
        "com.cy", "net.cy", "org.cy",
        "com.mt", "net.mt", "org.mt",
        "com.gr", "net.gr", "org.gr",
        "com.ro", "net.ro", "org.ro",
        "com.bg", "net.bg", "org.bg",
        "com.hr", "net.hr", "org.hr",
        "com.rs", "net.rs", "org.rs",
        "com.si", "net.si", "org.si",
        "com.sk", "net.sk", "org.sk",
        "com.cz", "net.cz", "org.cz",
        "com.hu", "net.hu", "org.hu",
        "com.lt", "net.lt", "org.lt",
        "com.lv", "net.lv", "org.lv",
        "com.ee", "net.ee", "org.ee",
        "com.fi", "net.fi", "org.fi",
        "com.no", "net.no", "org.no",
        "com.se", "net.se", "org.se",
        "com.dk", "net.dk", "org.dk",
        "com.is", "net.is", "org.is",
        "com.pt", "net.pt", "org.pt",
        "com.es", "nom.es", "org.es",
        "com.de", "com.fr", "com.it", "com.nl", "com.be", "com.ch",
        "com.at", "com.ie", "com.ru", "com.by",
        // User-content hosts: each subdomain is a different owner.
        "github.io", "gitlab.io", "vercel.app", "netlify.app",
        "herokuapp.com", "azurewebsites.net", "cloudapp.net",
        "appspot.com", "firebaseapp.com", "web.app", "pages.dev",
        "workers.dev", "cloudfront.net", "s3.amazonaws.com",
        "elasticbeanstalk.com", "onrender.com", "fly.dev", "repl.co",
        "glitch.me", "blogspot.com", "wordpress.com", "js.org",
    )
}
