package com.boat.cinehead.ui.login

import java.util.Locale

/** One row of the "Choose Country" list. */
data class CountryEntry(val code: String, val name: String, val dial: String)

/**
 * Countries for "Choose Country": boAt's main markets first (as in the design: India, Bangladesh,
 * Nepal, Malaysia, UAE), then every other country A-Z. Display only: mobile login is +91 only,
 * every other country logs in with email.
 */
object CountryCodes {
    private val FEATURED = listOf("IN", "BD", "NP", "MY", "AE")

    /** Short names the design uses instead of Android's long ones. */
    private val SHORT_NAMES = mapOf("AE" to "UAE", "GB" to "UK", "US" to "USA")

    private val DIAL: Map<String, String> = (
        "AD376 AE971 AF93 AG1268 AI1264 AL355 AM374 AO244 AR54 AS1684 AT43 AU61 AW297 AZ994 " +
        "BA387 BB1246 BD880 BE32 BF226 BG359 BH973 BI257 BJ229 BM1441 BN673 BO591 BR55 BS1242 BT975 BW267 BY375 BZ501 " +
        "CA1 CD243 CF236 CG242 CH41 CI225 CK682 CL56 CM237 CN86 CO57 CR506 CU53 CV238 CY357 CZ420 " +
        "DE49 DJ253 DK45 DM1767 DO1809 DZ213 EC593 EE372 EG20 ER291 ES34 ET251 FI358 FJ679 FM691 FO298 FR33 " +
        "GA241 GB44 GD1473 GE995 GF594 GH233 GI350 GL299 GM220 GN224 GP590 GQ240 GR30 GT502 GU1671 GW245 GY592 " +
        "HK852 HN504 HR385 HT509 HU36 ID62 IE353 IL972 IN91 IQ964 IR98 IS354 IT39 JM1876 JO962 JP81 " +
        "KE254 KG996 KH855 KI686 KM269 KN1869 KP850 KR82 KW965 KY1345 KZ7 LA856 LB961 LC1758 LI423 LK94 LR231 LS266 LT370 LU352 LV371 LY218 " +
        "MA212 MC377 MD373 ME382 MG261 MH692 MK389 ML223 MM95 MN976 MO853 MQ596 MR222 MT356 MU230 MV960 MW265 MX52 MY60 MZ258 " +
        "NA264 NC687 NE227 NG234 NI505 NL31 NO47 NP977 NR674 NZ64 OM968 PA507 PE51 PF689 PG675 PH63 PK92 PL48 PR1787 PS970 PT351 PW680 PY595 " +
        "QA974 RE262 RO40 RS381 RU7 RW250 SA966 SB677 SC248 SD249 SE46 SG65 SI386 SK421 SL232 SM378 SN221 SO252 SR597 SS211 ST239 SV503 SY963 SZ268 " +
        "TC1649 TD235 TG228 TH66 TJ992 TL670 TM993 TN216 TO676 TR90 TT1868 TV688 TW886 TZ255 UA380 UG256 US1 UY598 UZ998 " +
        "VA39 VC1784 VE58 VG1284 VI1340 VN84 VU678 WS685 XK383 YE967 ZA27 ZM260 ZW263"
        ).split(' ').associate { it.take(2) to "+" + it.drop(2) }

    fun name(code: String): String =
        SHORT_NAMES[code] ?: Locale("", code).getDisplayCountry(Locale.ENGLISH).ifBlank { code }

    fun dial(code: String): String = DIAL[code].orEmpty()

    /** "IN" -> the Indian flag emoji (two regional-indicator letters). */
    fun flag(code: String): String =
        if (code.length != 2) "" else code.uppercase(Locale.ROOT)
            .map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

    val all: List<CountryEntry> by lazy {
        val featured = FEATURED.map { CountryEntry(it, name(it), dial(it)) }
        val rest = Locale.getISOCountries()
            .filter { it !in FEATURED }
            .map { CountryEntry(it, name(it), dial(it)) }
            .sortedBy { it.name }
        featured + rest
    }

    /** Matches the name ("ind"), the ISO code ("IN") or the dial code ("91" / "+91"). */
    fun search(query: String): List<CountryEntry> {
        val q = query.trim()
        if (q.isEmpty()) return all
        val digits = q.removePrefix("+")
        return all.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.code.equals(q, ignoreCase = true) ||
                (digits.isNotEmpty() && digits.all(Char::isDigit) && it.dial.removePrefix("+").startsWith(digits))
        }
    }
}
