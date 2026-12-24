package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.validation.CardSignatureMatch
import kotlinx.serialization.Serializable
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
enum class EMoneyIssuer(
    val displayName: String,
    val defaultCurrencyCode: String,
    val countryCode: String,
    val supportsPublicTxLog: Boolean,
) {
    MANDIRI_EMONEY("Mandiri e-Money", "IDR", "ID", false),
    BCA_FLAZZ("BCA Flazz", "IDR", "ID", false),
    BRI_BRIZZI("BRI BRIZZI", "IDR", "ID", false),
    BNI_TAPCASH("BNI TapCash", "IDR", "ID", true),
    BANK_DKI_JAKCARD("Bank DKI JakCard", "IDR", "ID", false),
    KMT_COMMUTER("KMT Commuter Line", "IDR", "ID", false),
    FELICA_TRANSIT_JP("FeliCa Transit IC (Suica/PASMO)", "JPY", "JP", true),
    SG_EZLINK("SG EZ-Link / CEPAS", "SGD", "SG", true),
    HK_OCTOPUS("HK Octopus", "HKD", "HK", false),
    EMV_BANK_CARD("EMV Bank Card (Read-Only)", "INTL", "INTL", false),
    UNKNOWN_EMONEY("Unknown E-Money Card", "IDR", "INTL", false),
}

@Serializable
data class EMoneyTransaction(
    val timestampText: String? = null,
    val amountMinorUnits: Long? = null,
    val balanceAfterMinorUnits: Long? = null,
    val typeLabel: String,
    val rawHex: String = "",
)

@Serializable
data class EMoneySnapshot(
    val id: Long = 0L,
    val cardId: String? = null,
    val signatureKey: String,
    val issuer: EMoneyIssuer,
    val cardNumber: String? = null,
    val balanceMinorUnits: Long,
    val deltaMinorUnits: Long? = null,
    val currencyCode: String = "IDR",
    val timestampEpochMs: Long,
    val note: String? = null,
    val category: String? = null,
)

@Serializable
data class EMoneyData(
    val issuer: EMoneyIssuer,
    val cardGeneration: String? = null,
    val balanceMinorUnits: Long,
    val currencyCode: String = issuer.defaultCurrencyCode,
    val cardNumber: String? = null,
    val lastCheckedEpochMs: Long,
    val lowBalanceThresholdMinorUnits: Long? = null,
    val transactions: List<EMoneyTransaction> = emptyList(),
    val readOnlyTranscript: List<ApduExchange> = emptyList(),
    val notes: String? = null,
)

@Serializable
enum class EMoneySessionState {
    IDLE,
    ARMED_WAITING_FOR_CARD,
    READING_CARD,
    ERROR,
}

@Serializable
sealed class EMoneyEvent {
    data class CardDetected(
        val uidHex: String?,
        val technologies: List<NfcTechnology>,
        val timestampEpochMs: Long,
    ) : EMoneyEvent()

    data class BalanceReadSuccess(
        val card: NfcCard,
        val snapshot: EMoneySnapshot,
        val savedToVault: Boolean,
        val signatureMatches: List<CardSignatureMatch> = emptyList(),
        val durationMs: Long,
    ) : EMoneyEvent()

    data class NotAnEMoneyCard(
        val uidHex: String?,
        val chipName: String?,
        val signatureMatches: List<CardSignatureMatch> = emptyList(),
        val reason: String,
        val probeReportJson: String? = null,
    ) : EMoneyEvent()

    data class ReadFailed(
        val uidHex: String?,
        val error: SystemError,
    ) : EMoneyEvent()
}

@Serializable
data class TopUpAppInfo(
    val displayName: String,
    val packageName: String,
    val category: String,
    val supportsNfcUpdateSaldo: Boolean = true,
)

@Serializable
data class EMoneyPortfolioSummary(
    val totalBalancesByCurrency: Map<String, Long>,
    val cardCount: Int,
    val lowBalanceCardCount: Int,
    val topUp30dByCurrency: Map<String, Long>,
    val spend30dByCurrency: Map<String, Long>,
)

object EMoneyAnalytics {
    val STANDARD_CATEGORIES: List<String> = listOf(
        "Toll",
        "Transit",
        "Parking",
        "Retail",
        "Top-Up",
        "Other",
    )

    private const val THIRTY_DAYS_MS = 30L * 86_400_000L

    fun summarize(
        cards: List<NfcCard>,
        snapshots: List<EMoneySnapshot>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): EMoneyPortfolioSummary {
        val balanceCards = cards.mapNotNull { it.eMoney }
            .filter { it.issuer != EMoneyIssuer.EMV_BANK_CARD }
        val totals = linkedMapOf<String, Long>()
        var lowCount = 0
        for (em in balanceCards) {
            val code = em.currencyCode.uppercase(Locale.US)
            totals[code] = (totals[code] ?: 0L) + em.balanceMinorUnits
            val thresh = em.lowBalanceThresholdMinorUnits
            if (thresh != null && em.balanceMinorUnits <= thresh) lowCount++
        }

        val cutoff = nowEpochMs - THIRTY_DAYS_MS
        val topUps = linkedMapOf<String, Long>()
        val spends = linkedMapOf<String, Long>()
        for (snap in snapshots) {
            if (snap.issuer == EMoneyIssuer.EMV_BANK_CARD) continue
            if (snap.timestampEpochMs < cutoff) continue
            val delta = snap.deltaMinorUnits ?: continue
            val code = snap.currencyCode.uppercase(Locale.US)
            if (delta > 0L) {
                topUps[code] = (topUps[code] ?: 0L) + delta
            } else if (delta < 0L) {
                spends[code] = (spends[code] ?: 0L) + kotlin.math.abs(delta)
            }
        }

        return EMoneyPortfolioSummary(
            totalBalancesByCurrency = totals,
            cardCount = balanceCards.size,
            lowBalanceCardCount = lowCount,
            topUp30dByCurrency = topUps,
            spend30dByCurrency = spends,
        )
    }

    fun exportExpensesCsv(
        snapshots: List<EMoneySnapshot>,
        cardNames: Map<String, String> = emptyMap(),
    ): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        fun esc(s: String): String = "\"${s.replace("\"", "\"\"")}\""
        return buildString {
            appendLine("Timestamp,Card,Issuer,Currency,Balance,Delta,Category,Note")
            snapshots.forEach { s ->
                val name = s.cardId?.let { cardNames[it] } ?: s.issuer.displayName
                val delta = s.deltaMinorUnits?.toString() ?: ""
                appendLine(
                    listOf(
                        esc(fmt.format(Date(s.timestampEpochMs))),
                        esc(name),
                        esc(s.issuer.displayName),
                        esc(s.currencyCode),
                        s.balanceMinorUnits.toString(),
                        delta,
                        esc(s.category.orEmpty()),
                        esc(s.note.orEmpty()),
                    ).joinToString(","),
                )
            }
        }.trimEnd()
    }

    fun exportExpensesMarkdown(
        snapshots: List<EMoneySnapshot>,
        cardNames: Map<String, String> = emptyMap(),
    ): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return buildString {
            appendLine("# YanNFC Multi Tool — E-Money Logbook")
            appendLine()
            appendLine("| Date | Card | Balance | Delta | Category | Note |")
            appendLine("| :--- | :--- | ---: | ---: | :--- | :--- |")
            snapshots.forEach { s ->
                val name = (s.cardId?.let { cardNames[it] } ?: s.issuer.displayName).replace("|", "/")
                val bal = EMoneyTopUpRegistry.formatBalance(s.balanceMinorUnits, s.currencyCode)
                val delta = s.deltaMinorUnits?.let { EMoneyTopUpRegistry.formatDelta(it, s.currencyCode) } ?: "—"
                val cat = s.category?.replace("|", "/") ?: "—"
                val note = s.note?.replace("|", "/") ?: ""
                appendLine("| ${fmt.format(Date(s.timestampEpochMs))} | $name | $bal | $delta | $cat | $note |")
            }
        }.trimEnd()
    }
}

object EMoneyTopUpRegistry {
    private val APP_LIVIN = TopUpAppInfo("Livin' by Mandiri", "id.bmri.livin", "Bank App", true)
    private val APP_MYBCA = TopUpAppInfo("myBCA", "com.bca.mybca.omni.android", "Bank App", true)
    private val APP_BCA_MOBILE = TopUpAppInfo("BCA mobile", "com.bca", "Bank App", true)
    private val APP_BRIMO = TopUpAppInfo("BRImo", "id.co.bri.brimo", "Bank App", true)
    private val APP_WONDR = TopUpAppInfo("wondr by BNI", "id.bni.wondr", "Bank App", true)
    private val APP_BNI_MOBILE = TopUpAppInfo("BNI Mobile Banking", "src.com.bni", "Bank App", true)
    private val APP_JAKONE = TopUpAppInfo("JakOne Mobile", "com.dki.portal", "Bank App", true)
    private val APP_CACCESS = TopUpAppInfo("C-Access", "com.kci.caccess", "Transit App", true)
    private val APP_KAI_ACCESS = TopUpAppInfo("Access by KAI", "com.kai.kaiticketing", "Transit App", true)
    private val APP_MOBILE_SUICA = TopUpAppInfo("Mobile Suica", "jp.co.jreast.mobilesuica", "Transit App", true)
    private val APP_SIMPLYGO = TopUpAppInfo("SimplyGo / EZ-Link", "com.ezlink.ezlink", "Transit App", true)
    private val APP_OCTOPUS = TopUpAppInfo("Octopus", "com.octopuscards.nfc_reader", "Transit App", true)
    private val APP_TOKOPEDIA = TopUpAppInfo("Tokopedia", "com.tokopedia.tkpd", "Marketplace", true)
    private val APP_SHOPEE = TopUpAppInfo("Shopee", "com.shopee.id", "Marketplace", true)
    private val APP_BLIBLI = TopUpAppInfo("Blibli", "blibli.mobile.commerce", "Marketplace", true)
    private val APP_DANA = TopUpAppInfo("DANA", "id.dana", "E-Wallet", true)
    private val APP_GOJEK = TopUpAppInfo("Gojek", "com.gojek.app", "E-Wallet", true)

    val ALL_PACKAGES: List<String> = listOf(
        APP_LIVIN,
        APP_MYBCA,
        APP_BCA_MOBILE,
        APP_BRIMO,
        APP_WONDR,
        APP_BNI_MOBILE,
        APP_JAKONE,
        APP_CACCESS,
        APP_KAI_ACCESS,
        APP_MOBILE_SUICA,
        APP_SIMPLYGO,
        APP_OCTOPUS,
        APP_TOKOPEDIA,
        APP_SHOPEE,
        APP_BLIBLI,
        APP_DANA,
        APP_GOJEK,
    ).map { it.packageName }.distinct()

    fun appsForIssuer(
        issuer: EMoneyIssuer,
        preferredPackage: String? = null,
        customPackages: Map<String, String> = emptyMap(),
    ): List<TopUpAppInfo> {
        val base = when (issuer) {
            EMoneyIssuer.MANDIRI_EMONEY -> listOf(APP_LIVIN, APP_TOKOPEDIA, APP_SHOPEE, APP_DANA, APP_GOJEK)
            EMoneyIssuer.BCA_FLAZZ -> listOf(APP_MYBCA, APP_BCA_MOBILE, APP_BLIBLI, APP_TOKOPEDIA)
            EMoneyIssuer.BRI_BRIZZI -> listOf(APP_BRIMO, APP_TOKOPEDIA, APP_SHOPEE, APP_DANA)
            EMoneyIssuer.BNI_TAPCASH -> listOf(APP_WONDR, APP_BNI_MOBILE, APP_TOKOPEDIA, APP_SHOPEE)
            EMoneyIssuer.BANK_DKI_JAKCARD -> listOf(APP_JAKONE, APP_TOKOPEDIA)
            EMoneyIssuer.KMT_COMMUTER -> listOf(APP_CACCESS, APP_KAI_ACCESS)
            EMoneyIssuer.FELICA_TRANSIT_JP -> listOf(APP_MOBILE_SUICA)
            EMoneyIssuer.SG_EZLINK -> listOf(APP_SIMPLYGO)
            EMoneyIssuer.HK_OCTOPUS -> listOf(APP_OCTOPUS)
            EMoneyIssuer.EMV_BANK_CARD -> emptyList()
            EMoneyIssuer.UNKNOWN_EMONEY -> listOf(APP_TOKOPEDIA, APP_SHOPEE, APP_DANA, APP_GOJEK)
        }.toMutableList()

        val customPkg = customPackages[issuer.name]?.trim()?.takeIf { it.isNotEmpty() }
        if (customPkg != null && base.none { it.packageName == customPkg }) {
            base += TopUpAppInfo(
                displayName = customPkg.substringAfterLast('.').replaceFirstChar { it.uppercase() },
                packageName = customPkg,
                category = "Custom App",
                supportsNfcUpdateSaldo = true,
            )
        }
        val pref = preferredPackage?.trim()?.takeIf { it.isNotEmpty() } ?: return base
        val idx = base.indexOfFirst { it.packageName == pref }
        if (idx > 0) {
            val item = base.removeAt(idx)
            base.add(0, item)
        } else if (idx == -1) {
            base.add(
                0,
                TopUpAppInfo(
                    displayName = pref.substringAfterLast('.').replaceFirstChar { it.uppercase() },
                    packageName = pref,
                    category = "Pinned App",
                    supportsNfcUpdateSaldo = true,
                ),
            )
        }
        return base
    }

    fun formatBalance(minorUnits: Long, currencyCode: String): String {
        val code = currencyCode.uppercase(Locale.US)
        val absValue = kotlin.math.abs(minorUnits)
        val sign = if (minorUnits < 0) "-" else ""
        return when (code) {
            "IDR" -> {
                val nf = NumberFormat.getIntegerInstance(Locale("in", "ID"))
                "${sign}Rp ${nf.format(absValue)}"
            }
            "JPY" -> {
                val nf = NumberFormat.getIntegerInstance(Locale.US)
                "${sign}¥${nf.format(absValue)}"
            }
            "SGD" -> {
                val dollars = absValue / 100L
                val cents = absValue % 100L
                "${sign}S$$dollars.${"%02d".format(Locale.US, cents)}"
            }
            "HKD" -> {
                val dollars = absValue / 10L
                val tenths = absValue % 10L
                "${sign}HK$$dollars.$tenths"
            }
            "INTL" -> "Metadata Only"
            else -> {
                val nf = NumberFormat.getIntegerInstance(Locale.US)
                "${sign}$code ${nf.format(absValue)}"
            }
        }
    }

    fun formatDelta(deltaMinorUnits: Long, currencyCode: String): String = when {
        deltaMinorUnits > 0 -> "+${formatBalance(deltaMinorUnits, currencyCode)}"
        deltaMinorUnits < 0 -> formatBalance(deltaMinorUnits, currencyCode)
        else -> formatBalance(0L, currencyCode)
    }

    fun maskCardNumber(cardNumber: String): String {
        val digits = cardNumber.filter { it.isLetterOrDigit() }
        if (digits.length <= 8) return digits
        val head = digits.take(4)
        val tail = digits.takeLast(4)
        val midGroups = ((digits.length - 8) / 4).coerceAtLeast(1)
        val middle = List(midGroups) { "••••" }.joinToString(" ")
        return "$head $middle $tail"
    }
}
