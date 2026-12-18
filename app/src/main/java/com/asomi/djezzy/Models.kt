package com.asomi.djezzy

data class AccountSession(
    val phone07: String,
    val msisdn: String,
    val accessToken: String,
    val refreshToken: String = "",
    val lastBalance: String = "-- DA",
    val lastValidity: String = "اضغط فحص الرصيد",
    val savedAt: Long = System.currentTimeMillis()
)

data class OfferItem(
    val id: String,
    val name: String,
    val code: String,
    val price: String,
    val type: String
)

data class OfferDisplayMeta(
    val cleanTitle: String,
    val dataVolume: String,
    val priceLabel: String,
    val validityLabel: String,
    val isFree: Boolean
)

data class AppConfig(
    val appName: String = "ASOMI Djezzy",
    val offerTitle: String = "🔥 عرض اليوم الخاص (60GB)",
    val offerCode: String = "GIFTWALKWIN6GDAY",
    val announcement: String = "اتصال مباشر بشبكة جيزي بدون بروكسي — يعمل حتى بدون رصيد إنترنت!",
    val maintenance: Boolean = false,
    val latestVersion: String = BuildConfig.VERSION_NAME,
    val latestVersionCode: Int = BuildConfig.VERSION_CODE,
    val apkUrl: String = "",
    val updateNotes: String = "",
    val forceUpdate: Boolean = false,
    val cooldownHours: Int = 168,
    val offers: List<OfferItem> = defaultOffers()
) {
    companion object {
        fun defaultOffers(): List<OfferItem> = listOf(
            OfferItem("mgm", "🎁 مكافأة 1GB (MGM)", "MGMBONUS1Go", "مجاني", "mgm"),
            OfferItem("o2", "⚡ 4GB (70 DA)", "BTLINTSPEEDDAY2Go", "70 DA", "prod"),
            OfferItem("o3", "🤝 5GB (90 DA)", "BTL500MBDAY", "90 DA", "prod"),
            OfferItem("o4", "🚀 10GB (300 DA)", "BTLINTSPEED300DA10GO", "300 DA", "prod"),
            OfferItem("o5", "💎 30GB (1000 DA)", "BTLINTSPEED1000DA30GO", "1000 DA", "prod"),
            OfferItem("o6", "👑 60GB (1500 DA)", "BTLINTSPEED1500DA60GO", "1500 DA", "prod"),
            OfferItem("o7", "👑 IMTIYAZ 800DA", "BTLHYBMONTHLY800DA", "800 DA", "prod"),
            OfferItem("o8", "👑 IMTIYAZ 1000DA", "BTLHYBMONTHLY1000DA", "1000 DA", "prod"),
            OfferItem("o9", "👑 IMTIYAZ 2000DA", "BTL2C2000", "2000 DA", "prod")
        )
    }
}

data class PendingLog(
    val id: String,
    val phone: String,
    val offer: String,
    val status: String,
    val time: String,
    val createdAt: Long,
    val offlineSync: Boolean
)

data class BalanceInfo(
    val success: Boolean,
    val mainBalance: String,
    val validity: String,
    val rawDetails: String
)

data class ApiResult(
    val success: Boolean,
    val title: String,
    val message: String,
    val httpCode: Int = 0,
    val rawBody: String = "",
    val accessToken: String = "",
    val refreshToken: String = ""
)
