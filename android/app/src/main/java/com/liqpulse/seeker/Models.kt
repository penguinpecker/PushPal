package com.liqpulse.seeker

import org.json.JSONObject

data class CoinGeckoRisk(
    val symbol: String,
    val priceUsd: Double,
    val priceChange24hPct: Double,
    val realizedVol24hPct: Double,
    val anomalousTradesCount: Int,
    val largestSellTvlPct: Double,
    val whaleWarning: String?,
    val sparkline: List<Double> = emptyList()
)

data class MonitoredPosition(
    val id: String,
    val protocol: String,
    val protocolLabel: String,
    val marketLabel: String,
    val side: String,
    val isLiveOnchain: Boolean,
    val collateralSymbol: String,
    val marketSymbol: String,
    val sizeUsd: Double,
    val collateralUsd: Double,
    val debtUsd: Double,
    val leverage: Double,
    val entryPriceUsd: Double,
    val markPriceUsd: Double,
    val liquidationPriceUsd: Double,
    val pnlUsd: Double,
    val pnlPct: Double,
    val healthFactor: Double,
    val distanceToLiqPct: Double,
    val sigmaToLiq: Double,
    val progressScore: Int,
    val riskLevel: String,
    val rescueUrl: String,
    val rescueLabel: String,
    val coingeckoRisk: CoinGeckoRisk?,
    // Rich Kamino lending telemetry
    val currentLtvPct: Double? = null,
    val liquidationLtvPct: Double? = null,
    val borrowLimitUsd: Double? = null,
    val borrowSymbol: String? = null,
    // Rich Magic Eden active listing telemetry
    val listedPriceSol: Double? = null,
    val floorPriceSol: Double? = null,
    val spreadToFloorPct: Double? = null,
    val nftMint: String? = null,
    val collectionName: String? = null
)

data class WalletSnapshot(
    val wallet: String,
    val fetchedAt: String,
    val apiTier: String,
    val positions: List<MonitoredPosition>,
    val mostAtRisk: MonitoredPosition?,
    val overallProgress: Int,
    val overallRisk: String,
    val notificationTitle: String,
    val notificationBody: String
)

data class LiquidationAlert(
    val alertId: String,
    val positionId: String,
    val severity: String,
    val title: String,
    val body: String,
    val progressScore: Int,
    val distanceToLiqPct: Double,
    val rescueUrl: String,
    val createdAt: String
)

object PulseParsers {
    private fun optNullableDouble(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }

    private fun optNullableString(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key, "").takeIf { it.isNotBlank() && it != "null" }
    }

    private fun parsePosition(p: JSONObject, fallbackIndex: Int): MonitoredPosition {
        val cgObj = p.optJSONObject("coingeckoRisk")
        val cgRisk = if (cgObj != null) {
            val warn = optNullableString(cgObj, "whaleWarning")
            val sparkArr = cgObj.optJSONArray("sparkline")
            val spark = mutableListOf<Double>()
            if (sparkArr != null) {
                for (j in 0 until sparkArr.length()) {
                    val v = sparkArr.optDouble(j, Double.NaN)
                    if (!v.isNaN() && v > 0) spark.add(v)
                }
            }
            CoinGeckoRisk(
                symbol = cgObj.optString("symbol", ""),
                priceUsd = cgObj.optDouble("priceUsd", 0.0),
                priceChange24hPct = cgObj.optDouble("priceChange24hPct", 0.0),
                realizedVol24hPct = cgObj.optDouble("realizedVol24hPct", 0.0),
                anomalousTradesCount = cgObj.optInt("anomalousTradesCount", 0),
                largestSellTvlPct = cgObj.optDouble("largestSellTvlPct", 0.0),
                whaleWarning = warn,
                sparkline = spark
            )
        } else null

        return MonitoredPosition(
            id = p.optString("id", "pos-$fallbackIndex"),
            protocol = p.optString("protocol", "kamino"),
            protocolLabel = p.optString("protocolLabel", "Solana DeFi"),
            marketLabel = p.optString("marketLabel", "SOL / USDC"),
            side = p.optString("side", "lending"),
            isLiveOnchain = p.optBoolean("isLiveOnchain", true),
            collateralSymbol = p.optString("collateralSymbol", "SOL"),
            marketSymbol = p.optString("marketSymbol", "SOL"),
            sizeUsd = p.optDouble("sizeUsd", 0.0),
            collateralUsd = p.optDouble("collateralUsd", 0.0),
            debtUsd = p.optDouble("debtUsd", 0.0),
            leverage = p.optDouble("leverage", 1.0),
            entryPriceUsd = p.optDouble("entryPriceUsd", 0.0),
            markPriceUsd = p.optDouble("markPriceUsd", 0.0),
            liquidationPriceUsd = p.optDouble("liquidationPriceUsd", 0.0),
            pnlUsd = p.optDouble("pnlUsd", 0.0),
            pnlPct = p.optDouble("pnlPct", 0.0),
            healthFactor = p.optDouble("healthFactor", 1.5),
            distanceToLiqPct = p.optDouble("distanceToLiqPct", 10.0),
            sigmaToLiq = p.optDouble("sigmaToLiq", 1.5),
            progressScore = p.optInt("progressScore", 50),
            riskLevel = p.optString("riskLevel", "WATCH"),
            rescueUrl = p.optString("rescueUrl", "https://jup.ag"),
            rescueLabel = p.optString("rescueLabel", "Open"),
            coingeckoRisk = cgRisk,
            currentLtvPct = optNullableDouble(p, "currentLtvPct"),
            liquidationLtvPct = optNullableDouble(p, "liquidationLtvPct"),
            borrowLimitUsd = optNullableDouble(p, "borrowLimitUsd"),
            borrowSymbol = optNullableString(p, "borrowSymbol"),
            listedPriceSol = optNullableDouble(p, "listedPriceSol"),
            floorPriceSol = optNullableDouble(p, "floorPriceSol"),
            spreadToFloorPct = optNullableDouble(p, "spreadToFloorPct"),
            nftMint = optNullableString(p, "nftMint"),
            collectionName = optNullableString(p, "collectionName")
        )
    }

    fun parseSnapshot(raw: String): WalletSnapshot {
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("positions")
        val positions = mutableListOf<MonitoredPosition>()

        if (arr != null) {
            for (i in 0 until arr.length()) {
                positions.add(parsePosition(arr.getJSONObject(i), i))
            }
        }

        val mostAtRiskObj = obj.optJSONObject("mostAtRisk")
        val mostAtRisk = mostAtRiskObj?.let { parsePosition(it, 0) }

        return WalletSnapshot(
            wallet = obj.optString("wallet", ""),
            fetchedAt = obj.optString("fetchedAt", ""),
            apiTier = obj.optString("apiTier", "demo"),
            positions = positions,
            mostAtRisk = mostAtRisk,
            overallProgress = obj.optInt("overallProgress", 100),
            overallRisk = obj.optString("overallRisk", "SAFE"),
            notificationTitle = obj.optString("notificationTitle", "PushPal · Watching"),
            notificationBody = obj.optString("notificationBody", "Live Solana position bar")
        )
    }

    fun parseAlert(raw: String): LiquidationAlert {
        val obj = JSONObject(raw)
        return LiquidationAlert(
            alertId = obj.optString("alertId", System.currentTimeMillis().toString()),
            positionId = obj.optString("positionId", obj.optString("title", "default-pos")),
            severity = obj.optString("severity", "WARNING"),
            title = obj.optString("title", "PushPal Alert"),
            body = obj.optString("body", "Position update"),
            progressScore = obj.optInt("progressScore", 50),
            distanceToLiqPct = obj.optDouble("distanceToLiqPct", 0.0),
            rescueUrl = obj.optString("rescueUrl", "https://jup.ag"),
            createdAt = obj.optString("createdAt", "")
        )
    }
}
