package com.moonbags.app.data.repo

import com.moonbags.app.data.local.GlobalEntity
import com.moonbags.app.data.local.HoldingEntity
import com.moonbags.app.data.local.MoonDatabase
import com.moonbags.app.data.local.QuoteEntity
import com.moonbags.app.data.remote.AccountClients
import com.moonbags.app.data.remote.HttpClients
import com.moonbags.app.data.remote.RemoteBalance
import com.moonbags.app.data.remote.SearchCoinDto
import com.moonbags.app.data.security.SecureCredentialStore
import com.moonbags.app.data.remote.MoonJson
import com.moonbags.app.domain.AssetIds
import com.moonbags.app.domain.CompactMoney
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

class MarketRepository(
    private val db: MoonDatabase,
    private val secrets: SecureCredentialStore,
    private val accounts: AccountClients = AccountClients(),
) {
    private val builtInCmcKey = ""
    val volumeRaw = MutableStateFlow<Map<String, String>>(emptyMap())
    val cardVolumes = MutableStateFlow<Map<String, Double>>(emptyMap())
    suspend fun remember(hit: SearchCoinDto, currency: String) = withContext(Dispatchers.IO) {
        if (hit.id.startsWith("cmc-") || hit.id.startsWith("dex")) {
            pinMeme(hit, currency)
            return@withContext
        }
        db.market().upsertQuotes(
            listOf(
                QuoteEntity(
                    coinId = hit.id,
                    symbol = hit.symbol.uppercase(),
                    name = hit.name,
                    price = hit.price,
                    marketCap = hit.marketCap,
                    change24h = hit.change24h,
                    sparkline = "",
                    imageUrl = hit.image.ifBlank { null },
                    currency = currency.lowercase(),
                    updatedAt = System.currentTimeMillis(),
                ),
            ),
        )
    }

    suspend fun searchTape(query: String): List<SearchCoinDto> = withContext(Dispatchers.IO) {
        val memes = runCatching { searchMemes(query, "all") }.getOrDefault(emptyList())
        val found = runCatching { HttpClients.gecko.search(query).coins.take(8) }.getOrDefault(emptyList())
        val ids = found.map { it.id }.filter { it.isNotBlank() }
        val markets = if (ids.isEmpty()) emptyList() else runCatching { HttpClients.gecko.markets("usd", ids.joinToString(",")) }.getOrDefault(emptyList())
        val priced = found.map { hit ->
            val row = markets.find { it.id == hit.id }
            hit.copy(
                symbol = hit.symbol.uppercase(),
                price = row?.currentPrice ?: hit.price,
                marketCap = row?.marketCap ?: hit.marketCap,
                image = logoFor(hit.id, row?.image ?: hit.large.ifBlank { hit.thumb }.ifBlank { hit.image }),
                change24h = row?.changeInCurrency ?: row?.change24h ?: hit.change24h,
                spark = row?.sparkline?.price?.joinToString(",") { it.toString() }.orEmpty(),
            )
        }
        (memes + priced).distinctBy { it.id }.take(12)
    }

    suspend fun searchMemes(query: String, chain: String): List<SearchCoinDto> = withContext(Dispatchers.IO) {
        val needle = query.trim()
        val found = runCatching { searchDex(needle) }.getOrDefault(emptyList())
        val filtered = found.filter { row -> chain == "all" || row.chain.equals(chain, true) }
        if (isContract(needle) || filtered.isNotEmpty()) return@withContext filtered.take(12)
        memeCatalog().filter { row ->
            (chain == "all" || row.chain.equals(chain, true)) &&
                (needle.isEmpty() || row.name.contains(needle, true) || row.symbol.contains(needle, true))
        }.take(12)
    }

    suspend fun pinMeme(hit: SearchCoinDto, currency: String) = withContext(Dispatchers.IO) {
        val spark = memeSpark(hit.id)
        val row = memeCatalog().find { it.id == hit.id } ?: hit
        db.market().upsertQuotes(
            listOf(
                QuoteEntity(
                    coinId = row.id,
                    symbol = row.symbol.uppercase(),
                    name = row.name,
                    price = if (hit.price > 0) hit.price else row.price,
                    marketCap = row.marketCap,
                    change24h = if (hit.change24h != 0.0) hit.change24h else row.change24h,
                    sparkline = spark,
                    imageUrl = logoFor(row.id, hit.image.ifBlank { row.image }),
                    currency = currency.lowercase(),
                    updatedAt = System.currentTimeMillis(),
                ),
            ),
        )
    }

    suspend fun refresh(currency: String, watchIds: List<String>) = withContext(Dispatchers.IO) {
        val fiat = currency.lowercase()
        val geckoIds = (watchIds.filter { !it.startsWith("cmc-") && !it.startsWith("dex") } + AssetIds.bySymbol.values).distinct()
        val ids = geckoIds.joinToString(",")
        coroutineScope {
            val gecko = async { runCatching { HttpClients.gecko.global().data }.getOrNull() }
            val cmc = async { cmcGlobal() }
            val markets = async { runCatching { HttpClients.gecko.markets(fiat, ids) }.getOrDefault(emptyList()) }
            val spots = async { cmcSpots(fiat) }
            val memes = async { refreshMemes(watchIds, fiat, System.currentTimeMillis()) }
            val geckoData = gecko.await()
            val cmcData = cmc.await()
            db.market().upsertGlobal(
                GlobalEntity(
                    currency = fiat,
                    marketCap = cmcData?.first ?: geckoData?.totalMarketCap?.get(fiat) ?: geckoData?.totalMarketCap?.get("usd") ?: 0.0,
                    volume = cmcData?.second ?: geckoData?.totalVolume?.get(fiat) ?: geckoData?.totalVolume?.get("usd") ?: 0.0,
                    change24h = cmcData?.third ?: geckoData?.change24h ?: 0.0,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            val now = System.currentTimeMillis()
            val spotMap = spots.await()
            val marketRows = markets.await()
            if (marketRows.isNotEmpty() || spotMap.isNotEmpty()) db.market().upsertQuotes(
                marketRows.map { coin ->
                    val symbol = coin.symbol.uppercase()
                    val spot = spotMap[symbol]
                    QuoteEntity(
                        coinId = coin.id,
                        symbol = symbol,
                        name = coin.name,
                        price = spot?.first?.takeIf { it > 0 } ?: coin.currentPrice ?: 0.0,
                        marketCap = spot?.third?.takeIf { it > 0 } ?: coin.marketCap ?: 0.0,
                        change24h = spot?.second ?: coin.changeInCurrency ?: coin.change24h ?: 0.0,
                        sparkline = coin.sparkline?.price?.joinToString(",") { it.toString() }.orEmpty(),
                        imageUrl = coin.image,
                        currency = fiat,
                        updatedAt = now,
                    )
                },
            )
            memes.await()
        }
        runCatching { refreshListed(watchIds, fiat) }.onFailure { error ->
            android.util.Log.e("MoonBags", "CMC list refresh failed: ${error.message}")
        }
        runCatching { forceCardVolumes(watchIds) }.onFailure { error ->
            android.util.Log.e("MoonBagsVol", "volume pass failed: ${error.message}")
        }
    }

    private suspend fun forceCardVolumes(watchIds: List<String>) {
        val wanted = watchIds.filter { it.isNotBlank() }.toSet()
        val rows = db.market().quotes().filter { it.coinId in wanted }
        if (rows.isEmpty()) return
        val found = cardVolumes.value.toMutableMap()
        val next = rows.map { row ->
            val volume = coinQuoteVolume(row)
            if (volume > 0.0) found[row.coinId] = volume else found.remove(row.coinId)
            cardVolumes.value = found.toMap()
            android.util.Log.i("MoonBagsVol", "saved ${row.symbol} $volume")
            row.copy(volume24h = volume)
        }
        db.market().upsertQuotes(next)
        volumeRaw.value = emptyMap()
    }

    private fun coinQuoteVolume(row: QuoteEntity): Double {
        if (row.coinId.startsWith("dex")) {
            return runCatching { dexScreenerVolume(row.coinId) }.getOrElse { error ->
                android.util.Log.e("MoonBagsVol", "${row.symbol} ${error.message}")
                0.0
            }
        }
        val numeric = runCatching { cmcNumericId(row.coinId) }.getOrDefault("")
        if (numeric.isBlank()) return 0.0
        val key = secrets.cmcKey().ifBlank { builtInCmcKey }
        val body = runCatching {
            if (key.isNotBlank()) {
                cmc("https://pro-api.coinmarketcap.com/v2/cryptocurrency/quotes/latest?id=$numeric&convert=USD")
            } else {
                cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/quote/latest?id=$numeric&convertId=2781")
            }
        }.getOrElse { error ->
            android.util.Log.e("MoonBagsVol", "${row.symbol} ${error.message}")
            return 0.0
        }
        val raw = usdQuoteText(body)
        android.util.Log.i("MoonBagsVol", "${row.symbol} $raw")
        return firstVolumeNumber(raw)
    }

    fun screenerVolume(coinId: String): Double {
        if (!coinId.startsWith("dex")) return 0.0
        return runCatching { dexScreenerVolume(coinId) }.getOrDefault(0.0)
    }

    private fun dexScreenerVolume(id: String): Double {
        val address = dexAddress(id)
        if (address.isBlank()) return 0.0
        val url = "https://api.dexscreener.com/latest/dex/tokens/$address"
        android.util.Log.i("MoonBagsVol", url)
        val pair = JSONObject(getJson(url)).optJSONArray("pairs")?.optJSONObject(0)
        val volume = jsonAmount(pair?.optJSONObject("volume"), "h24")
        android.util.Log.i("MoonBagsVol", "volume=$volume")
        return volume
    }

    private fun geckoContractVolume(id: String): Double {
        val address = dexAddress(id)
        val network = dexNetwork(id)
        if (address.isBlank() || network.isBlank()) return 0.0
        val token = runCatching {
            val body = geckoGet("https://api.geckoterminal.com/api/v2/networks/$network/tokens/$address")
            val attrs = JSONObject(body).optJSONObject("data")?.optJSONObject("attributes")
            h24Volume(attrs?.optJSONObject("volume_usd"))
        }.getOrDefault(0.0)
        if (token > 0.0) return token
        val pools = geckoGet("https://api.geckoterminal.com/api/v2/networks/$network/tokens/$address/pools?page=1")
        val pool = JSONObject(pools).optJSONArray("data")?.optJSONObject(0)?.optJSONObject("attributes")
        return h24Volume(pool?.optJSONObject("volume_usd"))
    }

    private fun h24Volume(box: org.json.JSONObject?): Double = jsonAmount(box, "h24")

    private fun dexNetwork(id: String): String {
        val raw = when {
            id.startsWith("dexsol-") -> "solana"
            id.startsWith("dexbase-") -> "base"
            id.startsWith("dex-") -> id.removePrefix("dex-").substringBefore("-")
            else -> ""
        }
        return when (raw.lowercase()) {
            "ethereum", "eth" -> "eth"
            "binance-smart-chain", "bnb", "bsc" -> "bsc"
            "polygon", "matic" -> "polygon_pos"
            "avalanche", "avax" -> "avax"
            else -> raw.lowercase()
        }
    }

    private fun usdQuoteText(body: String): String {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return body.take(800)
        val data = root.opt("data") ?: return body.take(800)
        val coin = when (data) {
            is org.json.JSONArray -> data.optJSONObject(0)
            is JSONObject -> {
                val nested = data.keys().asSequence().firstOrNull()?.let { data.opt(it) }
                when (nested) {
                    is JSONObject -> if (nested.has("quote") || nested.has("quotes") || nested.has("id")) nested else data
                    is org.json.JSONArray -> nested.optJSONObject(0)
                    else -> data
                }
            }
            else -> null
        } ?: return body.take(800)
        val parent = quoteParent(coin)
        val usd = parent.optJSONObject("USD") ?: parent.optJSONObject("2781") ?: parent
        return usd.toString()
    }

    private fun firstVolumeNumber(quoteJson: String): Double {
        val quote = runCatching { JSONObject(quoteJson) }.getOrNull() ?: return 0.0
        val preferred = listOf("volume24h", "volume_24h", "vol_24h", "volume24H", "volume")
        for (key in preferred) {
            val number = amount(quote, key)
            if (number > 0.0) return number
        }
        val keys = quote.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (!key.contains("vol", ignoreCase = true)) continue
            val number = amount(quote, key)
            if (number > 0.0) return number
        }
        return 0.0
    }

    private suspend fun refreshListed(watchIds: List<String>, fiat: String) {
        val wanted = watchIds.filter { it.isNotBlank() && !it.startsWith("dex") }.toSet()
        if (wanted.isEmpty()) return
        val rows = db.market().quotes().filter { it.coinId in wanted }
        if (rows.isEmpty()) return
        val key = secrets.cmcKey().ifBlank { builtInCmcKey }
        val volumes = mutableMapOf<String, Double>()
        val fresh = if (key.isNotBlank()) {
            android.util.Log.i("MoonBags", "CMC list refresh using saved key")
            runCatching { proQuotes(rows, fiat, volumes) }.getOrElse { error ->
                android.util.Log.e("MoonBags", "CMC pro quotes failed: ${error.message}")
                emptyMap()
            }.ifEmpty {
                android.util.Log.e("MoonBags", "CMC pro quotes empty, trying public quotes")
                volumes.clear()
                publicQuotes(rows, fiat, volumes)
            }
        } else {
            android.util.Log.i("MoonBags", "CMC list refresh using default key")
            publicQuotes(rows, fiat, volumes)
        }
        if (fresh.isEmpty()) android.util.Log.e("MoonBags", "CMC list refresh returned no quotes")
        val latest = runCatching { latestVolumes(rows) }.getOrElse { error ->
            android.util.Log.e("MoonBags", "CMC volume failed: ${error.message}")
            emptyMap()
        }
        val now = System.currentTimeMillis()
        db.market().upsertQuotes(
            rows.map { row ->
                val quote = fresh[row.coinId]
                val holders = runCatching { dexHolderCount(row) }.getOrElse { error ->
                    android.util.Log.e("MoonBags", "CMC ${row.symbol} holders failed: ${error.message}")
                    ""
                }
                val priced = if (quote == null) row else row.copy(
                    price = quote.first,
                    change24h = quote.second,
                    marketCap = if (quote.third > 0.0) quote.third else row.marketCap,
                    currency = fiat,
                    updatedAt = now,
                )
                priced.copy(
                    volume24h = latest[row.coinId] ?: 0.0,
                    holders = holders,
                )
            },
        )
    }

    private fun proQuotes(rows: List<QuoteEntity>, fiat: String, volumes: MutableMap<String, Double>): Map<String, Triple<Double, Double, Double>> {
        val convert = fiat.uppercase()
        val numeric = rows.filter { row ->
            val id = row.coinId.removePrefix("cmc-")
            row.coinId.startsWith("cmc-") && id.all { it.isDigit() }
        }
        val slugs = rows.filter { !it.coinId.startsWith("cmc-") && !it.coinId.startsWith("dex") }
        val out = mutableMapOf<String, Triple<Double, Double, Double>>()
        if (numeric.isNotEmpty()) {
            val ids = numeric.joinToString(",") { it.coinId.removePrefix("cmc-") }
            out += readProQuotes(cmc("https://pro-api.coinmarketcap.com/v2/cryptocurrency/quotes/latest?id=$ids&convert=$convert"), rows, convert, volumes)
        }
        if (slugs.isNotEmpty()) {
            val slug = slugs.joinToString(",") { java.net.URLEncoder.encode(it.coinId, "UTF-8") }
            out += readProQuotes(cmc("https://pro-api.coinmarketcap.com/v2/cryptocurrency/quotes/latest?slug=$slug&convert=$convert"), rows, convert, volumes)
        }
        return out
    }

    private fun readProQuotes(
        body: String,
        rows: List<QuoteEntity>,
        convert: String,
        volumes: MutableMap<String, Double>,
    ): Map<String, Triple<Double, Double, Double>> {
        val data = JSONObject(body).optJSONObject("data") ?: return emptyMap()
        val out = mutableMapOf<String, Triple<Double, Double, Double>>()
        val keys = data.keys()
        while (keys.hasNext()) {
            val raw = data.opt(keys.next())
            val coin = when (raw) {
                is JSONObject -> raw
                is org.json.JSONArray -> raw.optJSONObject(0)
                else -> null
            } ?: continue
            val id = coin.optInt("id")
            val slug = coin.optString("slug")
            val row = rows.find { stored ->
                stored.coinId == slug || stored.coinId == id.toString() || stored.coinId == "cmc-$id"
            } ?: continue
            val quote = coin.optJSONObject("quote")?.optJSONObject(convert)
                ?: coin.optJSONObject("quote")?.optJSONObject("USD")
                ?: continue
            val price = quote.optDouble("price")
            if (!price.isFinite() || price <= 0.0) continue
            val change = quote.optDouble("percent_change_24h")
            val cap = quote.optDouble("market_cap")
            val volume = readUsdVolume(coin.optString("symbol"), quoteParent(coin))
            out[row.coinId] = Triple(price, if (change.isFinite()) change else row.change24h, if (cap.isFinite()) cap else 0.0)
            volumes[row.coinId] = volume
        }
        return out
    }

    private fun publicQuotes(rows: List<QuoteEntity>, fiat: String, volumes: MutableMap<String, Double>): Map<String, Triple<Double, Double, Double>> {
        val bySymbol = mutableMapOf<String, Double>()
        val listed = runCatching { cmcSpots(fiat, bySymbol) }.getOrElse { error ->
            android.util.Log.e("MoonBags", "CMC listing failed: ${error.message}")
            emptyMap()
        }
        val out = mutableMapOf<String, Triple<Double, Double, Double>>()
        rows.forEach { row ->
            val fromList = listed[row.symbol.uppercase()]
            if (fromList != null) {
                out[row.coinId] = fromList
                volumes[row.coinId] = bySymbol[row.symbol.uppercase()] ?: 0.0
                return@forEach
            }
            val spot = runCatching { cmcByIdentity(row.coinId, fiat) }.getOrElse { error ->
                android.util.Log.e("MoonBags", "CMC ${row.symbol} failed: ${error.message}")
                null
            }
            if (spot != null) {
                out[row.coinId] = spot
                volumes[row.coinId] = runCatching { detailVolume(row.coinId) }.getOrElse { error ->
                    android.util.Log.e("MoonBags", "CMC ${row.symbol} volume failed: ${error.message}")
                    0.0
                }
            } else {
                android.util.Log.e("MoonBags", "CMC ${row.symbol} returned no quote")
            }
        }
        return out
    }

    private fun latestVolumes(rows: List<QuoteEntity>): Map<String, Double> {
        val targets = rows.filter { !it.coinId.startsWith("dex") }
        if (targets.isEmpty()) return emptyMap()
        val out = mutableMapOf<String, Double>()
        val key = secrets.cmcKey().ifBlank { builtInCmcKey }
        if (key.isNotBlank()) {
            val keyed = mutableMapOf<String, Double>()
            runCatching { proQuotes(targets, "usd", keyed) }.onFailure { error ->
                android.util.Log.e("MoonBags", "CMC volume quotes failed: ${error.message}")
            }
            keyed.forEach { (id, volume) -> if (volume > 0.0) out[id] = volume }
        }
        val missing = targets.filter { (out[it.coinId] ?: 0.0) <= 0.0 }
        if (missing.isNotEmpty()) out.putAll(publicUsdVolumes(missing))
        android.util.Log.i("MoonBags", "CMC volume filled ${out.size} of ${targets.size}")
        return out
    }

    private fun publicUsdVolumes(rows: List<QuoteEntity>): Map<String, Double> {
        val idToCoin = linkedMapOf<String, String>()
        rows.forEach { row ->
            val numeric = runCatching { cmcNumericId(row.coinId) }.getOrElse { error ->
                android.util.Log.e("MoonBags", "CMC ${row.symbol} id failed: ${error.message}")
                ""
            }
            if (numeric.isNotBlank()) idToCoin[numeric] = row.coinId
            else android.util.Log.e("MoonBags", "CMC ${row.symbol} has no id for volume. coinId=${row.coinId}")
        }
        if (idToCoin.isEmpty()) return emptyMap()
        val body = cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/quote/latest?id=${idToCoin.keys.joinToString(",")}&convertId=2781")
        android.util.Log.i("MoonBags", "CMC quotes/latest bytes=${body.length}")
        val root = JSONObject(body)
        val list = root.optJSONArray("data") ?: org.json.JSONArray().put(root.optJSONObject("data") ?: JSONObject())
        val out = mutableMapOf<String, Double>()
        for (index in 0 until list.length()) {
            val coin = list.optJSONObject(index) ?: continue
            val coinId = idToCoin[coin.optInt("id").toString()]
                ?: rows.find { it.coinId == coin.optString("slug") }?.coinId
                ?: continue
            val volume = readUsdVolume(coin.optString("symbol").ifBlank { coinId }, quoteParent(coin))
            if (volume > 0.0) out[coinId] = volume
        }
        return out
    }

    private fun quoteParent(coin: org.json.JSONObject): org.json.JSONObject {
        coin.optJSONObject("quote")?.let { return it }
        val parent = org.json.JSONObject()
        val quotes = coin.optJSONArray("quotes") ?: return parent
        for (index in 0 until quotes.length()) {
            val quote = quotes.optJSONObject(index) ?: continue
            val name = quote.optString("name")
            if (name.equals("USD", true)) parent.put("USD", quote)
            if (name == "2781") parent.put("2781", quote)
        }
        return parent
    }

    private fun readUsdVolume(symbol: String, parent: org.json.JSONObject): Double {
        val usd = parent.optJSONObject("USD")
        val numbered = parent.optJSONObject("2781")
        logUsdQuote(symbol, usd ?: numbered)
        val fromUsd = amount(usd, "volume24h")
        if (fromUsd > 0.0) return fromUsd
        val fromId = amount(numbered, "volume24h")
        if (fromId > 0.0) return fromId
        val fromSnake = amount(usd, "volume_24h")
        if (fromSnake > 0.0) return fromSnake
        val fromSnakeId = amount(numbered, "volume_24h")
        if (fromSnakeId > 0.0) return fromSnakeId
        val scan = usd ?: numbered
        if (scan != null) {
            val keys = scan.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (!key.contains("volume", ignoreCase = true)) continue
                val number = amount(scan, key)
                if (number > 0.0) return number
            }
        }
        android.util.Log.e("MoonBags", "CMC $symbol volume missing. quote=${usd ?: numbered ?: parent}")
        return 0.0
    }

    private fun logUsdQuote(symbol: String, quote: org.json.JSONObject?) {
        if (quote == null) {
            android.util.Log.e("MoonBags", "CMC $symbol USD quote missing")
            return
        }
        android.util.Log.i("MoonBags", "CMC $symbol USD quote keys=${jsonKeys(quote)}")
        android.util.Log.i("MoonBags", "CMC $symbol volume24h=${quote.opt("volume24h")} volume_24h=${quote.opt("volume_24h")}")
        val keys = quote.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key.contains("volume", ignoreCase = true)) {
                android.util.Log.i("MoonBags", "CMC $symbol volume key=$key raw=${quote.opt(key)}")
            }
        }
    }

    private fun jsonKeys(value: org.json.JSONObject?): String {
        if (value == null) return ""
        return value.keys().asSequence().joinToString(",")
    }

    private fun usdQuoteVolume(quotes: org.json.JSONArray?): Double {
        if (quotes == null) return 0.0
        var fallback = 0.0
        for (index in 0 until quotes.length()) {
            val quote = quotes.optJSONObject(index) ?: continue
            val value = amount(quote, "volume_24h", "volume24h")
            val name = quote.optString("name")
            if (name.equals("USD", true) || name == "2781") return value
            if (fallback <= 0.0 && value > 0.0) fallback = value
        }
        return fallback
    }

    private fun amount(source: org.json.JSONObject?, vararg keys: String): Double {
        if (source == null) return 0.0
        for (key in keys) {
            if (!source.has(key) || source.isNull(key)) continue
            val number = when (val value = source.opt(key)) {
                is Number -> value.toDouble()
                is String -> value.replace(",", "").toDoubleOrNull()
                else -> value?.toString()?.replace(",", "")?.toDoubleOrNull()
            }
            if (number != null && number.isFinite() && number > 0.0) return number
        }
        return 0.0
    }

    suspend fun trackWallet(chain: String, address: String) = withContext(Dispatchers.IO) {
        val trimmed = address.trim()
        val rows = accounts.publicWallet(chain, trimmed)
        if (rows.isEmpty()) error("No supported balance on that address")
        val source = if (chain == "sol") "SOL" else "ETH"
        val keep = db.holdings().all().filter { it.source == source && it.address != trimmed }
        db.holdings().deleteSource(source)
        db.holdings().upsert(keep + rows.toHoldings(trimmed))
    }

    suspend fun addManual(symbol: String, amount: Double) = withContext(Dispatchers.IO) {
        val ticker = symbol.trim().uppercase()
        db.holdings().upsert(
            listOf(
                HoldingEntity(
                    id = "manual:$ticker",
                    source = "MANUAL",
                    symbol = ticker,
                    coinId = AssetIds.idFor(ticker),
                    amount = amount,
                    label = "Manual",
                    address = null,
                ),
            ),
        )
    }

    suspend fun removeHolding(id: String) = withContext(Dispatchers.IO) {
        db.holdings().delete(id)
    }

    private fun List<RemoteBalance>.toHoldings(address: String?) = map { row ->
        HoldingEntity(
            id = "${row.source}:${address ?: "exchange"}:${row.symbol}",
            source = row.source,
            symbol = row.symbol,
            coinId = row.coinId,
            amount = row.amount,
            label = row.label,
            address = address,
        )
    }

    private var memeCache: Pair<Long, List<SearchCoinDto>>? = null

    private fun memeCatalog(): List<SearchCoinDto> {
        val cached = memeCache
        if (cached != null && System.currentTimeMillis() - cached.first < 90_000) return cached.second
        val body = cmc(
            "https://api.coinmarketcap.com/data-api/v3/cryptocurrency/listing?start=1&limit=200&sortBy=market_cap&sortType=desc&convert=USD&cryptoType=tokens&tagSlugs=memes&aux=platform",
        )
        val rows = MoonJson.json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("cryptoCurrencyList")?.jsonArray.orEmpty().mapNotNull { element ->
            val coin = element.jsonObject
            val platform = coin["platform"]?.jsonObject?.get("slug")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (platform != "solana" && platform != "base") return@mapNotNull null
            val id = coin["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val quote = coin["quotes"]?.jsonArray?.firstOrNull()?.jsonObject
            SearchCoinDto(
                id = "cmc-$id",
                symbol = coin["symbol"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty(),
                name = coin["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                chain = if (platform == "solana") "Solana" else "Base",
                marketCap = quote?.get("marketCap")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                price = quote?.get("price")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                change24h = quote?.get("percentChange24h")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                image = "https://s2.coinmarketcap.com/static/img/coins/64x64/$id.png",
            )
        }
        memeCache = System.currentTimeMillis() to rows
        return rows
    }

    private fun isContract(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.matches(Regex("^0x[a-fA-F0-9]{40}$")) || trimmed.matches(Regex("^[1-9A-HJ-NP-Za-km-z]{32,44}$"))
    }

    private fun searchDex(query: String): List<SearchCoinDto> {
        if (query.length < 2) return emptyList()
        val fromCmc = runCatching { searchCmcDex(query) }.getOrDefault(emptyList())
        if (fromCmc.isNotEmpty()) return fromCmc
        return runCatching { searchDexScreener(query) }.getOrDefault(emptyList())
    }

    private fun searchCmcDex(query: String): List<SearchCoinDto> {
        val body = cmc("https://pro-api.coinmarketcap.com/public-api/v1/dex/search?q=${java.net.URLEncoder.encode(query, "UTF-8")}")
        val tokens = MoonJson.json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("tks")?.jsonArray.orEmpty()
        return tokens.mapNotNull { element ->
            val token = element.jsonObject
            val platform = token["plt"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val address = token["addr"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val price = jsonDouble(token["pu"]) ?: jsonDouble(token["p"]) ?: 0.0
            SearchCoinDto(
                id = dexId(platform, address),
                symbol = token["s"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty(),
                name = token["n"]?.jsonPrimitive?.contentOrNull ?: "Token",
                chain = platform,
                marketCap = jsonDouble(token["mc"]) ?: 0.0,
                price = price,
                change24h = dexPercent(jsonDouble(token["pc24h"]) ?: jsonDouble(token["p24h"]) ?: 0.0),
                image = logoFor(dexId(platform, address), token["l"]?.jsonPrimitive?.contentOrNull ?: token["lg"]?.jsonPrimitive?.contentOrNull ?: ""),
            )
        }.distinctBy { it.id }.take(12)
    }

    private fun searchDexScreener(query: String): List<SearchCoinDto> {
        val endpoint = if (isContract(query)) {
            "https://api.dexscreener.com/latest/dex/tokens/${java.net.URLEncoder.encode(query, "UTF-8")}"
        } else {
            "https://api.dexscreener.com/latest/dex/search?q=${java.net.URLEncoder.encode(query, "UTF-8")}"
        }
        val body = cmc(endpoint)
        val pairs = MoonJson.json.parseToJsonElement(body).jsonObject["pairs"]?.jsonArray.orEmpty()
        return pairs.mapNotNull { element ->
            val pair = element.jsonObject
            val chainId = pair["chainId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val base = pair["baseToken"]?.jsonObject ?: return@mapNotNull null
            val address = base["address"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val chain = chainId.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            SearchCoinDto(
                id = dexId(chainId, address),
                symbol = base["symbol"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty(),
                name = base["name"]?.jsonPrimitive?.contentOrNull ?: "Token",
                chain = chain,
                marketCap = jsonDouble(pair["marketCap"]) ?: jsonDouble(pair["fdv"]) ?: 0.0,
                price = pair["priceUsd"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
                change24h = pair["priceChange"]?.jsonObject?.get("h24")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                image = pair["info"]?.jsonObject?.get("imageUrl")?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }.distinctBy { it.id }.take(12)
    }

    private fun dexId(platform: String, address: String): String = when (platform.lowercase()) {
        "solana" -> "dexsol-$address"
        "base" -> "dexbase-$address"
        else -> "dex-${platform.lowercase()}-$address"
    }

    private fun dexAddress(id: String): String = when {
        id.startsWith("dexsol-") -> id.removePrefix("dexsol-")
        id.startsWith("dexbase-") -> id.removePrefix("dexbase-")
        id.startsWith("dex-") -> id.substringAfterLast("-")
        else -> id
    }

    private fun jsonDouble(element: kotlinx.serialization.json.JsonElement?): Double? {
        val primitive = element?.jsonPrimitive ?: return null
        return primitive.doubleOrNull ?: primitive.contentOrNull?.toDoubleOrNull()
    }

    private fun dexPercent(raw: Double): Double = if (kotlin.math.abs(raw) <= 1.0) raw * 100 else raw

    fun memeSpark(id: String): String {
        if (id.startsWith("cmc-")) {
            val numeric = id.removePrefix("cmc-")
            if (numeric.all { it.isDigit() }) {
                val one = fetchCmcChart(numeric, "1D")
                if (one.isNotBlank()) return one
                val seven = fetchCmcChart(numeric, "7D")
                if (seven.isNotBlank()) return seven
            }
        }
        if (id.startsWith("dex")) {
            val fromDex = dexSpark(id)
            if (fromDex.isNotBlank()) return fromDex
        }
        return ""
    }

    private fun fetchCmcChart(numericId: String, range: String): String = runCatching {
        val body = cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail/chart?id=$numericId&range=$range")
        val points = MoonJson.json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("points")?.jsonObject ?: return@runCatching ""
        val prices = points.entries.sortedBy { it.key.toLongOrNull() ?: 0L }.mapNotNull { entry ->
            entry.value.jsonObject["v"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.doubleOrNull
        }
        if (prices.size < 2) return@runCatching ""
        val step = (prices.size / 36).coerceAtLeast(1)
        prices.filterIndexed { index, _ -> index % step == 0 }.joinToString(",")
    }.getOrDefault("")

    private fun dexSpark(id: String): String = runCatching {
        val address = dexAddress(id)
        val network = when {
            id.startsWith("dexsol-") -> "solana"
            id.startsWith("dexbase-") -> "base"
            else -> return@runCatching ""
        }
        val direct = runCatching {
            ohlcvCloses("https://api.geckoterminal.com/api/v2/networks/$network/tokens/$address/ohlcv/hour?aggregate=1&limit=48")
        }.getOrDefault("")
        if (direct.isNotBlank()) return@runCatching direct
        val fromPool = runCatching {
            val pools = getJson("https://api.geckoterminal.com/api/v2/networks/$network/tokens/$address/pools?page=1")
            val pool = JSONObject(pools).optJSONArray("data")?.optJSONObject(0) ?: return@runCatching ""
            val poolId = pool.optJSONObject("attributes")?.optString("address").orEmpty()
                .ifBlank { pool.optString("id").substringAfter("_") }
            if (poolId.isBlank()) return@runCatching ""
            ohlcvCloses("https://api.geckoterminal.com/api/v2/networks/$network/pools/$poolId/ohlcv/hour?aggregate=1&limit=48&currency=usd")
        }.getOrDefault("")
        if (fromPool.isNotBlank()) return@runCatching fromPool
        geckoContractSpark(network, address)
    }.getOrDefault("")

    private fun geckoContractSpark(network: String, address: String): String = runCatching {
        val platform = if (network == "solana") "solana" else "base"
        val body = getJson("https://api.coingecko.com/api/v3/coins/$platform/contract/$address/market_chart?vs_currency=usd&days=1")
        val prices = JSONObject(body).optJSONArray("prices") ?: return@runCatching ""
        val values = List(prices.length()) { index -> prices.optJSONArray(index)?.optDouble(1) ?: Double.NaN }
            .filter { it > 0 && !it.isNaN() }
        if (values.size < 2) return@runCatching ""
        val step = (values.size / 36).coerceAtLeast(1)
        values.filterIndexed { index, _ -> index % step == 0 }.joinToString(",")
    }.getOrDefault("")

    private fun ohlcvCloses(url: String): String {
        val body = getJson(url)
        val list = MoonJson.json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("attributes")?.jsonObject?.get("ohlcv_list")?.jsonArray ?: return ""
        val prices = list.mapNotNull { it.jsonArray.getOrNull(4)?.jsonPrimitive?.doubleOrNull }.reversed()
        if (prices.size < 2) return ""
        return prices.joinToString(",")
    }

    suspend fun liveGlobal(): Triple<Double, Double, Double>? = withContext(Dispatchers.IO) { cmcGlobal() }

    private fun cmcGlobal(): Triple<Double, Double, Double>? = runCatching {
        val body = cmc("https://api.coinmarketcap.com/data-api/v3/global-metrics/quotes/latest")
        val quotes = JSONObject(body).getJSONObject("data").getJSONArray("quotes")
        var usd: JSONObject? = null
        for (index in 0 until quotes.length()) {
            val row = quotes.getJSONObject(index)
            val name = row.optString("name")
            val id = row.optInt("cryptoId")
            if (name.equals("USD", true) || id == 2781) usd = row
        }
        val row = usd ?: if (quotes.length() > 0) quotes.getJSONObject(0) else return null
        val cap = row.optDouble("totalMarketCap")
        if (!cap.isFinite() || cap < 100_000_000_000.0) return null
        Triple(cap, row.optDouble("totalVolume24H"), row.optDouble("totalMarketCapYesterdayPercentageChange"))
    }.getOrNull()

    suspend fun freshCmc(currency: String, coins: List<Pair<String, String>>): Map<String, Triple<Double, Double, Double>> = withContext(Dispatchers.IO) {
        val listed = cmcSpots(currency.lowercase())
        if (coins.isEmpty()) return@withContext listed
        val missing = coins.filter { (symbol, _) -> symbol.uppercase() !in listed }
        if (missing.isEmpty()) return@withContext listed
        val extra = coroutineScope {
            missing.take(12).map { (symbol, id) ->
                async {
                    val spot = cmcByIdentity(id, currency.lowercase()) ?: return@async null
                    symbol.uppercase() to spot
                }
            }.mapNotNull { it.await() }
        }
        listed + extra
    }

    private fun cmcSpots(currency: String, volumes: MutableMap<String, Double>? = null): Map<String, Triple<Double, Double, Double>> = runCatching {
        val convert = currency.uppercase()
        val body = cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/listing?start=1&limit=200&sortBy=market_cap&sortType=desc&convert=$convert&cryptoType=all&tagType=all&audited=false")
        val list = JSONObject(body).getJSONObject("data").getJSONArray("cryptoCurrencyList")
        buildMap {
            for (index in 0 until list.length()) {
                val coin = list.getJSONObject(index)
                val symbol = coin.optString("symbol").uppercase()
                val quote = cmcQuote(coin.optJSONArray("quotes"), convert) ?: continue
                if (symbol.isNotBlank() && quote.first > 0) {
                    put(symbol, quote)
                    volumes?.set(symbol, cmcQuoteVolume(coin.optJSONArray("quotes"), convert))
                }
            }
        }
    }.getOrDefault(emptyMap())

    private fun cmcByIdentity(id: String, currency: String): Triple<Double, Double, Double>? {
        val convert = currency.uppercase()
        val numeric = id.removePrefix("cmc-")
        val url = if (id.startsWith("cmc-") && numeric.all { it.isDigit() }) {
            "https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail/lite?id=$numeric"
        } else if (id.isNotBlank() && !id.startsWith("dex")) {
            "https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail?slug=$id"
        } else {
            return null
        }
        return runCatching {
            val data = JSONObject(cmc(url)).optJSONObject("data") ?: return@runCatching null
            val stats = data.optJSONObject("statistics")
            val quote = cmcQuote(data.optJSONArray("quotes"), convert)
            val price = quote?.first ?: stats?.optDouble("price") ?: return@runCatching null
            if (!price.isFinite() || price <= 0) return@runCatching null
            val change = quote?.second ?: stats?.optDouble("priceChangePercentage24h") ?: 0.0
            val cap = quote?.third ?: stats?.optDouble("marketCap") ?: 0.0
            Triple(price, if (change.isFinite()) change else 0.0, if (cap.isFinite()) cap else 0.0)
        }.getOrNull()
    }

    private fun cmcQuote(quotes: org.json.JSONArray?, convert: String): Triple<Double, Double, Double>? {
        if (quotes == null || quotes.length() == 0) return null
        var chosen: org.json.JSONObject? = null
        for (index in 0 until quotes.length()) {
            val row = quotes.optJSONObject(index) ?: continue
            val name = row.optString("name")
            if (name.equals(convert, true) || name.equals("USD", true) && chosen == null) chosen = row
            if (name.equals(convert, true)) {
                chosen = row
                break
            }
        }
        val row = chosen ?: quotes.optJSONObject(0) ?: return null
        val price = row.optDouble("price")
        if (!price.isFinite() || price <= 0) return null
        val change = row.optDouble("percentChange24h")
        val cap = row.optDouble("marketCap")
        return Triple(price, if (change.isFinite()) change else 0.0, if (cap.isFinite()) cap else 0.0)
    }

    private fun cmcQuoteVolume(quotes: org.json.JSONArray?, convert: String): Double {
        if (quotes == null || quotes.length() == 0) return 0.0
        var chosen: org.json.JSONObject? = null
        for (index in 0 until quotes.length()) {
            val row = quotes.optJSONObject(index) ?: continue
            val name = row.optString("name")
            if (name.equals(convert, true) || name.equals("USD", true) && chosen == null) chosen = row
            if (name.equals(convert, true)) {
                chosen = row
                break
            }
        }
        val row = chosen ?: quotes.optJSONObject(0) ?: return 0.0
        val volume = row.optDouble("volume24h").takeIf { it.isFinite() && it > 0.0 }
            ?: row.optDouble("volume_24h").takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0
        return volume
    }

    private fun detailVolume(id: String): Double {
        val numeric = cmcNumericId(id)
        if (numeric.isBlank()) return 0.0
        val data = JSONObject(cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail?id=$numeric")).optJSONObject("data") ?: return 0.0
        val fromQuote = cmcQuoteVolume(data.optJSONArray("quotes"), "USD")
        if (fromQuote > 0.0) return fromQuote
        return data.optJSONObject("statistics")?.optDouble("volume24h")?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    }

    private fun dexHolderCount(row: QuoteEntity): String {
        val identity = tokenIdentity(row) ?: return ""
        val platform = java.net.URLEncoder.encode(identity.first, "UTF-8")
        val address = java.net.URLEncoder.encode(identity.second, "UTF-8")
        val path = "/v1/dex/holders/count?platform=$platform&tokenAddress=$address"
        val key = secrets.cmcKey().ifBlank { builtInCmcKey }
        val body = if (key.isNotBlank()) {
            runCatching { cmc("https://pro-api.coinmarketcap.com$path") }.getOrElse { error ->
                android.util.Log.e("MoonBags", "CMC ${row.symbol} holders key failed: ${error.message}")
                cmc("https://pro-api.coinmarketcap.com/public-api$path")
            }
        } else {
            cmc("https://pro-api.coinmarketcap.com/public-api$path")
        }
        val data = JSONObject(body).opt("data") ?: return ""
        val raw = when (data) {
            is JSONObject -> listOf("count", "holderCount", "holders").firstNotNullOfOrNull { keyName ->
                when (val value = data.opt(keyName)) {
                    is Number -> value.toString()
                    is String -> value
                    else -> null
                }
            }.orEmpty()
            is Number -> data.toString()
            is String -> data
            else -> ""
        }
        val number = raw.replace(",", "").toDoubleOrNull() ?: return ""
        if (!number.isFinite() || number <= 0.0) return ""
        return number.toLong().toString()
    }

    private fun tokenIdentity(row: QuoteEntity): Pair<String, String>? {
        val id = row.coinId
        if (id.startsWith("dexsol-")) return "solana" to dexAddress(id)
        if (id.startsWith("dexbase-")) return "base" to dexAddress(id)
        if (id.startsWith("dex-")) {
            val rest = id.removePrefix("dex-")
            val platform = rest.substringBefore("-")
            val address = rest.substringAfter("-")
            if (platform.isNotBlank() && address.isNotBlank()) return dexPlatform(platform) to address
        }
        val numeric = cmcNumericId(id)
        if (numeric.isBlank()) return null
        val data = JSONObject(cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail?id=$numeric")).optJSONObject("data") ?: return null
        val platforms = data.optJSONArray("platforms")
        if (platforms != null) {
            for (index in 0 until platforms.length()) {
                val item = platforms.optJSONObject(index) ?: continue
                val address = item.optString("contractAddress").ifBlank { item.optString("contract_address") }
                val platform = dexPlatform(item.optString("contractPlatform").ifBlank { item.optString("platform") })
                if (address.isNotBlank() && platform.isNotBlank()) return platform to address
            }
        }
        return null
    }

    private fun dexPlatform(raw: String): String {
        val text = raw.lowercase()
        return when {
            "solana" in text -> "solana"
            "base" in text -> "base"
            "bnb" in text || "bep20" in text || "binance" in text -> "bsc"
            "ethereum" in text || text == "eth" -> "ethereum"
            "polygon" in text -> "polygon"
            "arbitrum" in text -> "arbitrum"
            "avalanche" in text -> "avalanche"
            "tron" in text -> "tron"
            text.isBlank() -> ""
            else -> text.trim().replace(" ", "-")
        }
    }

    private fun tapeFacts(row: QuoteEntity): Pair<Double, String> {
        if (row.coinId.startsWith("dex")) {
            val volume = runCatching { widgetVolume(row.coinId, row.symbol, row.name) }.getOrDefault(0.0)
            val holders = dexHolders(row.coinId)
            if (volume > 0.0 || holders.isNotBlank()) return volume to holders
        }
        val numeric = cmcNumericId(row.coinId)
        if (numeric.isBlank()) return 0.0 to ""
        val data = JSONObject(cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail?id=$numeric")).optJSONObject("data")
            ?: return 0.0 to ""
        val stats = data.optJSONObject("statistics")
        var volume = positive(stats, "volume24h", "volume24H", "volumeYesterday")
        if (volume <= 0.0) volume = positive(data, "volume", "volume24h", "dexVolume", "cexVolume")
        val quotes = data.optJSONArray("quotes")
        if (volume <= 0.0 && quotes != null) {
            for (index in 0 until quotes.length()) {
                val quote = quotes.optJSONObject(index) ?: continue
                val value = positive(quote, "volume24h", "volume24H")
                if (value > 0.0 && (volume <= 0.0 || quote.optString("name").equals("USD", true))) volume = value
            }
        }
        val holderBox = data.optJSONObject("holders")
        val count = holderBox?.optDouble("holderCount")?.takeIf { it.isFinite() && it > 0.0 }
            ?: holderBox?.optDouble("dailyActive")?.takeIf { it.isFinite() && it > 0.0 }
            ?: data.optDouble("cdpTotalHolder").takeIf { it.isFinite() && it > 0.0 }
        if (volume <= 0.0) android.util.Log.e("MoonBags", "CMC ${row.symbol} volume missing")
        if (count == null) android.util.Log.e("MoonBags", "CMC ${row.symbol} holders missing")
        return volume to (count?.toLong()?.toString().orEmpty())
    }

    private fun positive(source: org.json.JSONObject?, vararg keys: String): Double {
        if (source == null) return 0.0
        return keys.firstNotNullOfOrNull { key -> source.optDouble(key).takeIf { it.isFinite() && it > 0.0 } } ?: 0.0
    }

    private fun dexHolders(id: String): String {
        val address = dexAddress(id)
        val network = when {
            id.startsWith("dexsol-") -> "solana"
            id.startsWith("dexbase-") -> "base"
            id.startsWith("dex-") -> id.removePrefix("dex-").substringBefore("-")
            else -> return ""
        }
        if (address.isBlank() || network.isBlank()) return ""
        val body = getJson("https://api.geckoterminal.com/api/v2/networks/$network/tokens/$address")
        val attributes = JSONObject(body).optJSONObject("data")?.optJSONObject("attributes") ?: return ""
        val count = attributes.optJSONObject("holders")?.optDouble("count") ?: attributes.optDouble("holders_count")
        if (!count.isFinite() || count <= 0.0) return ""
        return count.toLong().toString()
    }

    private fun logoFor(id: String, image: String): String {
        if (image.startsWith("http")) return image
        val numeric = id.removePrefix("cmc-")
        if (id.startsWith("cmc-") && numeric.all { it.isDigit() }) {
            return "https://s2.coinmarketcap.com/static/img/coins/64x64/$numeric.png"
        }
        return image
    }

    private suspend fun refreshMemes(watchIds: List<String>, fiat: String, now: Long) {
        val rows = db.market().quotes().filter { it.coinId in watchIds && (it.coinId.startsWith("cmc-") || it.coinId.startsWith("dex")) }
        if (rows.isEmpty()) return
        val next = coroutineScope {
            rows.map { row ->
                async {
                    val fresh = runCatching { memeLive(row.coinId) }.getOrElse { error ->
                        android.util.Log.e("MoonBags", "CMC ${row.symbol} failed: ${error.message}")
                        null
                    }
                    val spark = runCatching { memeSpark(row.coinId) }.getOrDefault("").ifBlank { row.sparkline }
                    val holders = if (row.coinId.startsWith("dex")) {
                        runCatching { dexHolderCount(row) }.getOrElse { error ->
                            android.util.Log.e("MoonBags", "CMC ${row.symbol} holders failed: ${error.message}")
                            ""
                        }
                    } else {
                        row.holders
                    }
                    row.copy(
                        price = fresh?.price?.takeIf { it > 0 } ?: row.price,
                        marketCap = fresh?.marketCap?.takeIf { it > 0 } ?: row.marketCap,
                        change24h = fresh?.change24h ?: row.change24h,
                        sparkline = spark,
                        volume24h = row.volume24h,
                        holders = holders,
                        imageUrl = logoFor(row.coinId, fresh?.image?.ifBlank { row.imageUrl.orEmpty() } ?: row.imageUrl.orEmpty()).ifBlank { row.imageUrl },
                        currency = fiat,
                        updatedAt = now,
                    )
                }
            }.map { it.await() }
        }
        val live = db.market().quotes().associate { it.coinId to it.volume24h }
        db.market().upsertQuotes(next.map { item ->
            val kept = live[item.coinId] ?: 0.0
            if (kept > item.volume24h) item.copy(volume24h = kept) else item
        })
    }

    private fun memeLive(id: String): SearchCoinDto? = runCatching {
        if (id.startsWith("cmc-")) {
            val numeric = id.removePrefix("cmc-")
            val body = cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail/lite?id=$numeric")
            val stats = MoonJson.json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("statistics")?.jsonObject
            SearchCoinDto(
                id = id,
                price = stats?.get("price")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                marketCap = stats?.get("marketCap")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                change24h = stats?.get("priceChangePercentage24h")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                image = logoFor(id, ""),
            )
        } else {
            val address = dexAddress(id)
            val body = cmc("https://api.dexscreener.com/latest/dex/tokens/$address")
            val pair = MoonJson.json.parseToJsonElement(body).jsonObject["pairs"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@runCatching null
            SearchCoinDto(
                id = id,
                price = pair["priceUsd"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
                marketCap = pair["marketCap"]?.jsonPrimitive?.doubleOrNull ?: pair["fdv"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                change24h = pair["priceChange"]?.jsonObject?.get("h24")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                image = pair["info"]?.jsonObject?.get("imageUrl")?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }.getOrNull()

    suspend fun coinStats(hit: SearchCoinDto): CoinStats = withContext(Dispatchers.IO) {
        val prices = hit.spark.split(",").mapNotNull { it.toDoubleOrNull() }
        var current = CoinStats(
            price = hit.price,
            marketCap = hit.marketCap,
            network = hit.chain,
            contract = contractOf(hit),
            prices = prices,
            caps = scaledCaps(prices, hit.price, hit.marketCap),
            candles = candlesFrom(prices),
        )
        val failures = mutableListOf<String>()
        fun take(block: () -> CoinStats?) {
            runCatching { block() }
                .onSuccess { next -> if (next != null) current = mergeStats(current, next) }
                .onFailure { error -> failures += error.message?.ifBlank { null } ?: "Request failed" }
        }
        val numeric = hit.id.removePrefix("cmc-")
        when {
            hit.id.startsWith("cmc-") && numeric.all { it.isDigit() } -> take { cmcStats(numeric, current) }
            !hit.id.startsWith("dex") && hit.id.isNotBlank() -> take { geckoStats(hit.id, current) }
        }
        val contract = current.contract.ifBlank { contractOf(hit) }
        val platform = geckoPlatform(hit)
        if (contract.isNotBlank() && platform.isNotBlank() && current.prices.size < 2) {
            take { geckoByContract(platform, contract, current) }
        }
        if (current.prices.size < 2 && contract.isNotBlank()) {
            take { terminalHistory(geckoTerminalNetwork(platform, hit), contract, current) }
        }
        if (isSolana(hit, current.network) && contract.isNotBlank()) {
            take { solanaMint(contract, current) }
            take { terminalHolders(contract, current) }
        }
        val facts = try {
            sameCardFacts(hit)
        } catch (_: Exception) {
            0.0 to ""
        }
        val extra = runCatching { pageFacts(hit) }.getOrDefault(Triple(0.0, 0, ""))
        val ready = current.prices.size >= 2
        current.copy(
            volume = facts.first.takeIf { it > 0.0 } ?: current.volume,
            holders = facts.second.ifBlank { current.holders },
            ath = extra.first.takeIf { it > 0.0 } ?: current.ath,
            rank = extra.second.takeIf { it > 0 } ?: current.rank,
            network = extra.third.ifBlank { current.network },
            activity = "—",
            holdTime = "—",
            candles = current.candles.ifEmpty { candlesFrom(current.prices) },
            caps = current.caps.ifEmpty { scaledCaps(current.prices, current.price, current.marketCap) },
            error = if (ready) "" else failures.lastOrNull() ?: "No price history returned",
        )
    }

    private fun pageFacts(hit: SearchCoinDto): Triple<Double, Int, String> {
        val detail = runCatching { cmcDetail(hit) }.getOrNull()
        val numeric = when {
            hit.id.startsWith("cmc-") -> hit.id.removePrefix("cmc-").takeIf { it.all(Char::isDigit) }.orEmpty()
            else -> runCatching { cmcNumericId(hit.id) }.getOrDefault("")
        }.ifBlank { detail?.optInt("id")?.takeIf { it > 0 }?.toString().orEmpty() }
            .ifBlank { dexTokenId(hit) }
        android.util.Log.i("MoonBagsInfo", "coin ${hit.id} ${hit.symbol} cmcId=$numeric")
        var ath = 0.0
        var rank = 0
        if (numeric.isNotBlank()) {
            val performance = loggedCmc(
                "ath",
                "https://pro-api.coinmarketcap.com/v2/cryptocurrency/price-performance-stats/latest?id=$numeric",
            )
            ath = performanceHigh(performance, numeric)
            val quotes = loggedCmc(
                "rank",
                "https://pro-api.coinmarketcap.com/v2/cryptocurrency/quotes/latest?id=$numeric",
            )
            rank = quotesRank(quotes, numeric)
        }
        if (ath <= 0.0) ath = detailHigh(detail)
        if (rank <= 0) rank = detail?.optJSONObject("statistics")?.optInt("rank") ?: 0
        val network = when {
            hit.id.startsWith("dex") -> dexTokenPlatform(hit).ifBlank { detailPlatform(detail) }.ifBlank { networkFromId(hit.id) }
            else -> ""
        }
        android.util.Log.i("MoonBagsInfo", "parsed ${hit.symbol} ath=$ath rank=$rank network=$network")
        return Triple(ath, rank, network)
    }

    private fun loggedCmc(label: String, url: String): String = try {
        val body = cmc(url)
        android.util.Log.i("MoonBagsInfo", "$label $url ${body.take(1800)}")
        body
    } catch (error: Exception) {
        android.util.Log.i("MoonBagsInfo", "$label FAILED $url ${error.message}")
        ""
    }

    private fun cmcDetail(hit: SearchCoinDto): JSONObject? {
        val slugs = listOf(
            hit.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-'),
            hit.symbol.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-'),
        ).filter { it.isNotBlank() }.distinct()
        for (slug in slugs) {
            val body = loggedCmc("detail", "https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail?slug=$slug")
            val data = runCatching { JSONObject(body).optJSONObject("data") }.getOrNull() ?: continue
            if (data.optInt("id") <= 0) continue
            val symbol = data.optString("symbol")
            if (hit.symbol.isNotBlank() && symbol.isNotBlank() && !symbol.equals(hit.symbol, true)) continue
            return data
        }
        return null
    }

    private fun performanceHigh(body: String, numeric: String): Double {
        if (body.isBlank()) return 0.0
        val data = runCatching { JSONObject(body).optJSONObject("data") }.getOrNull() ?: return 0.0
        val coin = data.optJSONObject(numeric) ?: firstObject(data) ?: return 0.0
        val quote = coin.optJSONObject("periods")?.optJSONObject("all_time")?.optJSONObject("quote") ?: return 0.0
        return jsonHigh(quote.optJSONObject("USD")).takeIf { it > 0.0 } ?: jsonHigh(quote.optJSONObject("2781"))
    }

    private fun quotesRank(body: String, numeric: String): Int {
        if (body.isBlank()) return 0
        val data = runCatching { JSONObject(body).optJSONObject("data") }.getOrNull() ?: return 0
        val coin = data.optJSONObject(numeric) ?: firstObject(data) ?: return 0
        val rank = coin.optInt("cmc_rank")
        return if (rank > 0) rank else 0
    }

    private fun detailHigh(data: JSONObject?): Double {
        val stats = data?.optJSONObject("statistics") ?: return 0.0
        val raw = stats.opt("highAllTime")
        val value = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
        return if (value.isFinite() && value > 0.0) value else 0.0
    }

    private fun detailPlatform(data: JSONObject?): String {
        val platforms = data?.optJSONArray("platforms") ?: return ""
        val first = platforms.optJSONObject(0) ?: return ""
        return first.optString("contractPlatform").ifBlank { first.optString("platform") }
    }

    private fun dexTokenId(hit: SearchCoinDto): String {
        val token = dexToken(hit) ?: return ""
        listOf("cid", "cryptoId", "cmcId", "id").forEach { key ->
            val raw = token.opt(key)
            val text = when (raw) {
                is Number -> raw.toLong().toString()
                is String -> raw
                else -> ""
            }
            if (text.isNotBlank() && text.all { it.isDigit() } && text != "0") return text
        }
        return ""
    }

    private fun dexTokenPlatform(hit: SearchCoinDto): String {
        val token = dexToken(hit) ?: return ""
        val direct = token.optString("plt").ifBlank { token.optString("platform") }
            .ifBlank { token.optString("pn") }
            .ifBlank { token.optString("network") }
            .ifBlank { token.optString("chain") }
        if (direct.isNotBlank() && !direct.all { it.isDigit() }) return direct
        val nested = token.optJSONObject("platform")
        return nested?.optString("name").orEmpty().ifBlank { nested?.optString("slug").orEmpty() }
    }

    private fun dexToken(hit: SearchCoinDto): JSONObject? {
        if (!hit.id.startsWith("dex")) return null
        val address = dexAddress(hit.id)
        if (address.isBlank()) return null
        val body = loggedCmc(
            "dex-token",
            "https://pro-api.coinmarketcap.com/public-api/v1/dex/search?q=${java.net.URLEncoder.encode(address, "UTF-8")}",
        )
        if (body.isBlank()) return null
        val tokens = runCatching { JSONObject(body).optJSONObject("data")?.optJSONArray("tks") }.getOrNull() ?: return null
        for (index in 0 until tokens.length()) {
            val token = tokens.optJSONObject(index) ?: continue
            if (token.optString("addr").equals(address, true)) return token
        }
        return null
    }

    private fun networkFromId(id: String): String = when {
        id.startsWith("dexsol-") -> "Solana"
        id.startsWith("dexbase-") -> "Base"
        id.startsWith("dex-") -> id.removePrefix("dex-").substringBefore("-")
        else -> ""
    }

    private fun firstObject(data: JSONObject): JSONObject? {
        val keys = data.keys()
        return if (keys.hasNext()) data.optJSONObject(keys.next()) else null
    }

    private fun jsonHigh(quote: JSONObject?): Double {
        if (quote == null) return 0.0
        val value = when (val raw = quote.opt("high")) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
        return if (value.isFinite() && value > 0.0) value else 0.0
    }

    private suspend fun sameCardFacts(hit: SearchCoinDto): Pair<Double, String> {
        val row = db.market().quotes().find { it.coinId == hit.id } ?: QuoteEntity(
            coinId = hit.id,
            symbol = hit.symbol,
            name = hit.name,
            price = hit.price,
            marketCap = hit.marketCap,
            change24h = hit.change24h,
            sparkline = hit.spark,
            imageUrl = hit.image,
            currency = "usd",
            updatedAt = 0L,
        )
        val volume = if (hit.id.startsWith("dex")) {
            screenerVolume(hit.id).takeIf { it > 0.0 } ?: row.volume24h
        } else {
            runCatching { detailVolume(hit.id) }.getOrDefault(0.0).takeIf { it > 0.0 } ?: row.volume24h
        }
        val holders = runCatching { dexHolderCount(row) }.getOrDefault("")
            .ifBlank { if (hit.id.startsWith("dex")) runCatching { dexHolders(hit.id) }.getOrDefault("") else "" }
            .ifBlank { row.holders }
        return volume to holders
    }

    suspend fun detailSeries(hit: SearchCoinDto, range: String): Pair<List<Double>, List<Double>> = withContext(Dispatchers.IO) {
        val raw = runCatching {
            when {
                hit.id.startsWith("dex") -> terminalRange(hit, range)
                else -> {
                    val numeric = runCatching { cmcNumericId(hit.id) }.getOrDefault("")
                    if (numeric.isNotBlank()) cmcRangeSeries(numeric, range) else geckoIdRange(hit.id, range)
                }
            }
        }.getOrDefault(emptyList<Double>() to emptyList())
        val prices = raw.first
        val caps = raw.second.ifEmpty { scaledCaps(prices, hit.price, hit.marketCap) }
        thinAligned(prices, caps)
    }

    private fun cmcRangeSeries(id: String, range: String): Pair<List<Double>, List<Double>> {
        val apiRange = when (range) {
            "1W", "1w" -> "7D"
            "All", "All Time" -> "ALL"
            else -> "1D"
        }
        val body = cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail/chart?id=$id&range=$apiRange")
        val points = JSONObject(body).optJSONObject("data")?.optJSONObject("points") ?: return emptyList<Double>() to emptyList()
        val rows = mutableListOf<Triple<Long, Double, Double>>()
        val keys = points.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val stamp = key.toLongOrNull() ?: continue
            val values = points.optJSONObject(key)?.optJSONArray("v") ?: continue
            val price = values.optDouble(0)
            val cap = values.optDouble(2)
            if (price > 0.0) rows += Triple(stamp, price, if (cap.isFinite() && cap > 0.0) cap else 0.0)
        }
        if (rows.size < 2) return emptyList<Double>() to emptyList()
        rows.sortBy { it.first }
        val last = rows.last().first
        val window = when (range) {
            "15 min", "15m" -> 15 * 60L
            "1H", "1h" -> 60 * 60L
            else -> Long.MAX_VALUE
        }
        val kept = if (window == Long.MAX_VALUE) rows else rows.filter { last - it.first <= window }.ifEmpty { rows.takeLast(4) }
        val caps = kept.map { it.third }
        return kept.map { it.second } to if (caps.count { it > 0.0 } >= 2) caps else emptyList()
    }

    private fun geckoIdRange(id: String, range: String): Pair<List<Double>, List<Double>> {
        val days = when (range) {
            "1W", "1w" -> "7"
            "All", "All Time" -> "max"
            else -> "1"
        }
        val root = JSONObject(getJson("https://api.coingecko.com/api/v3/coins/$id/market_chart?vs_currency=usd&days=$days"))
        val prices = timedSeries(root.optJSONArray("prices"))
        val caps = timedSeries(root.optJSONArray("market_caps"))
        val last = prices.lastOrNull()?.first ?: return emptyList<Double>() to emptyList()
        val window = when (range) {
            "15 min", "15m" -> 15 * 60_000L
            "1H", "1h" -> 60 * 60_000L
            else -> Long.MAX_VALUE
        }
        val keptPrices = if (window == Long.MAX_VALUE) prices else prices.filter { last - it.first <= window }
        val keptCaps = if (window == Long.MAX_VALUE) caps else caps.filter { last - it.first <= window }
        return keptPrices.map { it.second } to keptCaps.map { it.second }
    }

    private fun timedSeries(array: org.json.JSONArray?): List<Pair<Long, Double>> {
        if (array == null) return emptyList()
        return List(array.length()) { index ->
            val row = array.optJSONArray(index)
            (row?.optLong(0) ?: 0L) to (row?.optDouble(1) ?: 0.0)
        }.filter { it.second > 0.0 }
    }

    private fun terminalRange(hit: SearchCoinDto, range: String): Pair<List<Double>, List<Double>> {
        val address = dexAddress(hit.id)
        val network = dexNetwork(hit.id)
        if (address.isBlank() || network.isBlank()) return emptyList<Double>() to emptyList()
        val spec = when (range) {
            "15 min", "15m" -> Triple("minute", 1, 15)
            "1H", "1h" -> Triple("minute", 1, 60)
            "24H" -> Triple("hour", 1, 24)
            "1W", "1w" -> Triple("hour", 1, 168)
            else -> Triple("day", 1, 1000)
        }
        val pools = getJson("https://api.geckoterminal.com/api/v2/networks/$network/tokens/$address/pools?page=1")
        val pool = JSONObject(pools).optJSONArray("data")?.optJSONObject(0) ?: return emptyList<Double>() to emptyList()
        val poolId = pool.optJSONObject("attributes")?.optString("address").orEmpty()
            .ifBlank { pool.optString("id").substringAfter("_") }
        if (poolId.isBlank()) return emptyList<Double>() to emptyList()
        val bars = getJson("https://api.geckoterminal.com/api/v2/networks/$network/pools/$poolId/ohlcv/${spec.first}?aggregate=${spec.second}&limit=${spec.third}&currency=usd")
        val list = JSONObject(bars).optJSONObject("data")?.optJSONObject("attributes")?.optJSONArray("ohlcv_list") ?: return emptyList<Double>() to emptyList()
        val closes = List(list.length()) { index -> list.optJSONArray(index)?.optDouble(4) ?: Double.NaN }
            .filter { it > 0.0 && !it.isNaN() }
            .reversed()
        if (closes.size < 2) return emptyList<Double>() to emptyList()
        val token = runCatching {
            JSONObject(getJson("https://api.geckoterminal.com/api/v2/networks/$network/tokens/$address")).optJSONObject("data")?.optJSONObject("attributes")
        }.getOrNull()
        val price = token?.optString("price_usd")?.toDoubleOrNull() ?: hit.price
        val cap = token?.optString("market_cap_usd")?.toDoubleOrNull()
            ?: token?.optString("fdv_usd")?.toDoubleOrNull()
            ?: hit.marketCap
        return closes to scaledCaps(closes, price, cap)
    }

    private fun thinAligned(prices: List<Double>, caps: List<Double>, max: Int = 180): Pair<List<Double>, List<Double>> {
        val size = maxOf(prices.size, caps.size)
        if (size <= max) return prices to caps
        val step = size / max.toDouble()
        val indexes = List(max) { (it * step).toInt().coerceAtMost(size - 1) }
        fun pick(list: List<Double>) = if (list.size < 2) list else indexes.map { list[it.coerceAtMost(list.lastIndex)] }
        return pick(prices) to pick(caps)
    }

    private fun mergeStats(base: CoinStats, next: CoinStats) = base.copy(
        price = next.price.takeIf { it > 0 } ?: base.price,
        marketCap = next.marketCap.takeIf { it > 0 } ?: base.marketCap,
        volume = next.volume.takeIf { it > 0 } ?: base.volume,
        circulating = next.circulating.takeIf { it > 0 } ?: base.circulating,
        ath = next.ath.takeIf { it > 0 } ?: base.ath,
        mintable = next.mintable.takeIf { it == "Yes" || it == "No" } ?: base.mintable,
        holders = next.holders.takeIf { it.isNotBlank() && it != "—" } ?: base.holders,
        network = next.network.ifBlank { base.network },
        contract = next.contract.ifBlank { base.contract },
        prices = next.prices.ifEmpty { base.prices },
        caps = next.caps.ifEmpty { base.caps },
        candles = next.candles.ifEmpty { base.candles },
    )

    private fun cmcStats(id: String, base: CoinStats): CoinStats? = runCatching {
        val data = JSONObject(cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail?id=$id")).optJSONObject("data") ?: return@runCatching null
        val stats = data.optJSONObject("statistics")
        val platforms = data.optJSONArray("platforms")
        val platform = if (platforms != null && platforms.length() > 0) platforms.optJSONObject(0) else null
        val chart = chartSeries(id)
        val circulating = stats?.optDouble("circulatingSupply")?.takeIf { it > 0 && !it.isNaN() } ?: 0.0
        val ath = readPositive(stats, "highAllTime", "ath", "allTimeHigh")
            ?: readPositive(data, "highAllTime", "ath", "allTimeHigh")
            ?: 0.0
        val holders = readPositive(stats, "holders", "holderCount", "holdersCount")
        base.copy(
            price = stats?.optDouble("price")?.takeIf { it > 0 } ?: base.price,
            marketCap = stats?.optDouble("marketCap")?.takeIf { it > 0 } ?: base.marketCap,
            volume = stats?.optDouble("volume24h")?.takeIf { it > 0 } ?: base.volume,
            circulating = circulating,
            ath = ath,
            holders = holders?.toLong()?.toString() ?: base.holders,
            network = platform?.optString("contractPlatform").orEmpty().ifBlank { base.network },
            contract = platform?.optString("contractAddress").orEmpty().ifBlank { base.contract },
            prices = chart.first.ifEmpty { base.prices },
            caps = chart.second.ifEmpty { base.caps },
            candles = candlesFrom(chart.first.ifEmpty { base.prices }),
        )
    }.getOrNull()

    private fun geckoStats(id: String, base: CoinStats): CoinStats? = runCatching {
        val body = getJson("https://api.coingecko.com/api/v3/coins/$id?localization=false&tickers=false&market_data=true&community_data=false&developer_data=false&sparkline=true")
        val root = JSONObject(body)
        val market = root.optJSONObject("market_data") ?: return@runCatching null
        val price = market.optJSONObject("current_price")?.optDouble("usd") ?: base.price
        val cap = market.optJSONObject("market_cap")?.optDouble("usd") ?: base.marketCap
        val spark = market.optJSONObject("sparkline_7d")?.optJSONArray("price")
        val circulating = market.optDouble("circulating_supply")
        val platforms = root.optJSONObject("platforms")
        val platformId = root.optString("asset_platform_id")
        val contract = platforms?.optString(platformId).orEmpty()
        val chart = runCatching { geckoChart(id) }.getOrDefault(emptyList<Double>() to emptyList())
        val prices = chart.first.ifEmpty {
            spark?.let { array -> List(array.length()) { index -> array.optDouble(index) }.filter { it > 0 } } ?: base.prices
        }
        val caps = chart.second.ifEmpty { scaledCaps(prices, price, cap) }
        base.copy(
            price = price.takeIf { it > 0 } ?: base.price,
            marketCap = cap.takeIf { it > 0 } ?: base.marketCap,
            volume = market.optJSONObject("total_volume")?.optDouble("usd")?.takeIf { it > 0 } ?: base.volume,
            circulating = circulating.takeIf { it > 0 && !it.isNaN() } ?: 0.0,
            ath = market.optJSONObject("ath")?.optDouble("usd")?.takeIf { it > 0 } ?: base.ath,
            mintable = base.mintable,
            network = platformId.ifBlank { base.network },
            contract = contract.ifBlank { base.contract },
            prices = prices,
            caps = caps,
            candles = candlesFrom(prices),
        )
    }.getOrNull()

    private fun dexStats(hit: SearchCoinDto, base: CoinStats): CoinStats? = runCatching {
        val address = hit.id.substringAfterLast("-")
        val body = cmc("https://api.dexscreener.com/latest/dex/tokens/$address")
        val pair = MoonJson.json.parseToJsonElement(body).jsonObject["pairs"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@runCatching null
        base.copy(
            price = pair["priceUsd"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: base.price,
            marketCap = pair["marketCap"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: base.marketCap,
            volume = pair["volume"]?.jsonObject?.get("h24")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: base.volume,
            network = pair["chainId"]?.jsonPrimitive?.contentOrNull ?: hit.chain,
            contract = pair["baseToken"]?.jsonObject?.get("address")?.jsonPrimitive?.contentOrNull ?: address,
            mintable = "—",
        )
    }.getOrNull()

    private fun chartSeries(id: String): Pair<List<Double>, List<Double>> = runCatching {
        val body = cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail/chart?id=$id&range=7D")
        val points = MoonJson.json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("points")?.jsonObject ?: return@runCatching emptyList<Double>() to emptyList()
        val rows = points.entries.sortedBy { it.key.toLongOrNull() ?: 0L }.mapNotNull { entry ->
            entry.value.jsonObject["v"]?.jsonArray?.map { it.jsonPrimitive.contentOrNull?.toDoubleOrNull() ?: 0.0 }
        }
        val prices = rows.mapNotNull { it.getOrNull(0)?.takeIf { price -> price > 0 } }
        val caps = rows.mapNotNull { it.getOrNull(2)?.takeIf { cap -> cap > 0 } }
        prices to caps
    }.getOrDefault(emptyList<Double>() to emptyList())

    private fun geckoChart(id: String): Pair<List<Double>, List<Double>> {
        val body = getJson("https://api.coingecko.com/api/v3/coins/$id/market_chart?vs_currency=usd&days=7")
        val root = JSONObject(body)
        return seriesOf(root.optJSONArray("prices")) to seriesOf(root.optJSONArray("market_caps"))
    }

    private fun geckoByContract(platform: String, address: String, base: CoinStats): CoinStats {
        val body = getJson("https://api.coingecko.com/api/v3/coins/$platform/contract/$address")
        val root = JSONObject(body)
        val id = root.optString("id")
        val merged = geckoStats(id.ifBlank { return base }, base) ?: base
        return merged.copy(contract = address, network = merged.network.ifBlank { platform })
    }

    private fun terminalHistory(network: String, address: String, base: CoinStats): CoinStats {
        if (network.isBlank()) error("No network for contract history")
        val pools = getJson("https://api.geckoterminal.com/api/v2/networks/$network/tokens/$address/pools?page=1")
        val pool = JSONObject(pools).optJSONArray("data")?.optJSONObject(0) ?: error("No pool for this token")
        val poolId = pool.optJSONObject("attributes")?.optString("address").orEmpty()
            .ifBlank { pool.optString("id").substringAfter("_") }
        if (poolId.isBlank()) error("Pool address missing")
        val bars = getJson("https://api.geckoterminal.com/api/v2/networks/$network/pools/$poolId/ohlcv/hour?aggregate=4&limit=42&currency=usd")
        val list = JSONObject(bars).optJSONObject("data")?.optJSONObject("attributes")?.optJSONArray("ohlcv_list")
            ?: error("No candle history")
        val rows = List(list.length()) { index -> list.optJSONArray(index) }
            .mapNotNull { row ->
                if (row == null || row.length() < 5) null else Ohlc(
                    open = row.optDouble(1),
                    high = row.optDouble(2),
                    low = row.optDouble(3),
                    close = row.optDouble(4),
                )
            }
            .filter { it.close > 0 }
            .reversed()
        if (rows.size < 2) error("Candle history was empty")
        val prices = rows.map { it.close }
        val token = runCatching { JSONObject(getJson("https://api.geckoterminal.com/api/v2/networks/$network/tokens/$address")).optJSONObject("data")?.optJSONObject("attributes") }.getOrNull()
        val price = token?.optString("price_usd")?.toDoubleOrNull() ?: base.price
        val cap = token?.optString("market_cap_usd")?.toDoubleOrNull() ?: token?.optString("fdv_usd")?.toDoubleOrNull() ?: base.marketCap
        return base.copy(
            price = price.takeIf { it > 0 } ?: prices.last(),
            marketCap = cap,
            prices = prices,
            caps = scaledCaps(prices, price, cap),
            candles = rows,
            contract = address,
            network = base.network.ifBlank { network },
        )
    }

    private fun terminalHolders(address: String, base: CoinStats): CoinStats {
        val body = getJson("https://api.geckoterminal.com/api/v2/networks/solana/tokens/$address/info")
        val attributes = JSONObject(body).optJSONObject("data")?.optJSONObject("attributes") ?: return base
        val count = attributes.optJSONObject("holders")?.optDouble("count")
            ?: attributes.optDouble("holders_count")
        val holders = count?.takeIf { !it.isNaN() && it > 0 }?.toLong()?.toString() ?: return base
        return base.copy(holders = holders)
    }

    private fun solanaMint(address: String, base: CoinStats): CoinStats {
        val payload = """{"jsonrpc":"2.0","id":1,"method":"getAccountInfo","params":["$address",{"encoding":"base64"}]}"""
        val request = Request.Builder()
            .url("https://api.mainnet-beta.solana.com")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        val text = HttpClients.okHttp.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("Solana RPC ${response.code}")
            body
        }
        val encoded = JSONObject(text).optJSONObject("result")?.optJSONObject("value")?.optJSONArray("data")?.optString(0)
            ?: error("Mint account was not found")
        val bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
        if (bytes.size < 45) error("Mint account was too short")
        val authority = leInt(bytes, 0)
        var supply = 0L
        for (index in 0 until 8) supply = supply or ((bytes[36 + index].toLong() and 0xff) shl (8 * index))
        val decimals = bytes[44].toInt() and 0xff
        val amount = supply.toDouble() / Math.pow(10.0, decimals.toDouble())
        return base.copy(
            circulating = amount.takeIf { it > 0 } ?: base.circulating,
            mintable = if (authority == 0) "No" else "Yes",
        )
    }

    private fun seriesOf(array: org.json.JSONArray?): List<Double> {
        if (array == null) return emptyList()
        return List(array.length()) { index -> array.optJSONArray(index)?.optDouble(1) ?: Double.NaN }.filter { it > 0 && !it.isNaN() }
    }

    private fun candlesFrom(prices: List<Double>): List<Ohlc> {
        if (prices.size < 2) return emptyList()
        val group = (prices.size / 28).coerceAtLeast(1)
        return prices.chunked(group).map { chunk -> Ohlc(chunk.first(), chunk.max(), chunk.min(), chunk.last()) }
    }

    private fun scaledCaps(prices: List<Double>, price: Double, cap: Double): List<Double> {
        if (prices.isEmpty() || price <= 0 || cap <= 0) return emptyList()
        return prices.map { cap * (it / price) }
    }

    private fun contractOf(hit: SearchCoinDto): String = when {
        hit.id.startsWith("dex") -> dexAddress(hit.id)
        hit.id.startsWith("0x") || hit.id.length in 32..48 -> hit.id
        else -> ""
    }

    private fun geckoPlatform(hit: SearchCoinDto): String = when {
        hit.id.startsWith("dexsol-") || hit.chain.contains("sol", true) -> "solana"
        hit.id.startsWith("dexbase-") || hit.chain.equals("base", true) -> "base"
        hit.chain.equals("ethereum", true) || hit.chain.equals("eth", true) -> "ethereum"
        else -> ""
    }

    private fun geckoTerminalNetwork(platform: String, hit: SearchCoinDto): String = when {
        platform == "ethereum" || hit.chain.equals("eth", true) -> "eth"
        platform.isNotBlank() -> platform
        hit.id.startsWith("dexsol-") -> "solana"
        hit.id.startsWith("dexbase-") -> "base"
        else -> ""
    }

    private fun isSolana(hit: SearchCoinDto, network: String): Boolean =
        hit.id.startsWith("dexsol-") || hit.chain.contains("sol", true) || network.contains("sol", true)

    private fun leInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)

    private fun mintableLabel(maxSupply: Double, circulating: Double): String = when {
        maxSupply.isNaN() -> "—"
        maxSupply <= 0.0 -> "Yes"
        circulating > 0.0 && circulating >= maxSupply * 0.995 -> "No"
        circulating > 0.0 -> "Yes"
        else -> "—"
    }

    private fun readPositive(source: JSONObject?, vararg keys: String): Double? {
        if (source == null) return null
        keys.forEach { key ->
            val direct = source.optDouble(key)
            if (!direct.isNaN() && direct > 0.0) return direct
            val nested = source.optJSONObject(key)
            val inner = nested?.optDouble("usd") ?: nested?.optDouble("price") ?: Double.NaN
            if (!inner.isNaN() && inner > 0.0) return inner
        }
        return null
    }

    private fun volumeActivity(today: Double, yesterday: Double): String {
        if (today <= 0.0) return "—"
        if (yesterday <= 0.0) return "Active"
        val change = (today - yesterday) / yesterday * 100.0
        val tone = if (change >= 0) "Up" else "Down"
        return tone + " " + String.format(java.util.Locale.US, "%.1f%%", kotlin.math.abs(change))
    }

    private fun getJson(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0")
            .header("Accept", "application/json")
            .get()
            .build()
        HttpClients.okHttp.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("HTTP ${response.code} from ${url.substringAfter("://").substringBefore("/")}")
            return text
        }
    }

    private fun cmc(url: String): String {
        val key = secrets.cmcKey().ifBlank { builtInCmcKey }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0")
            .header("Accept", "application/json")
            .header("Referer", "https://coinmarketcap.com/")
            .header("Origin", "https://coinmarketcap.com")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .apply { if (key.isNotBlank()) header("X-CMC_PRO_API_KEY", key) }
            .get()
            .build()
        HttpClients.okHttp.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) error(text.ifBlank { "CoinMarketCap ${response.code}" })
            return text
        }
    }

    fun geckoSparkline(coinId: String, symbol: String = "", name: String = ""): String {
        android.util.Log.i("MoonBags", "GeckoTerminal start coin=$coinId symbol=$symbol name=$name")
        val points = runCatching { geckoCloses(coinId, symbol, name) }.getOrElse { error ->
            android.util.Log.i("MoonBags", "GeckoTerminal failed coin=$coinId error=${error.message}")
            emptyList()
        }
        android.util.Log.i("MoonBags", "GeckoTerminal done coin=$coinId points=${points.size}")
        return if (points.size < 2) "" else points.joinToString(",")
    }

    private fun geckoCloses(coinId: String, symbol: String, name: String): List<Double> {
        val found = geckoPool(coinId, symbol, name)
        if (found == null) {
            android.util.Log.i("MoonBags", "GeckoTerminal no pool coin=$coinId symbol=$symbol name=$name")
            return emptyList()
        }
        val (network, pool) = found
        android.util.Log.i("MoonBags", "GeckoTerminal network=$network pool=$pool")
        val hourUrl = "https://api.geckoterminal.com/api/v2/networks/$network/pools/$pool/ohlcv/hour?aggregate=1&limit=168&currency=usd"
        val hour = geckoOhlcv(hourUrl)
        android.util.Log.i("MoonBags", "GeckoTerminal hour points=${hour.size}")
        if (hour.size >= 2) return hour
        val dayUrl = "https://api.geckoterminal.com/api/v2/networks/$network/pools/$pool/ohlcv/day?aggregate=1&limit=7&currency=usd"
        val day = geckoOhlcv(dayUrl)
        android.util.Log.i("MoonBags", "GeckoTerminal day points=${day.size}")
        return day
    }

    private fun geckoPool(coinId: String, symbol: String, name: String): Pair<String, String>? {
        val direct = when {
            coinId.startsWith("dexsol-") -> "solana" to coinId.removePrefix("dexsol-")
            coinId.startsWith("dexbase-") -> "base" to coinId.removePrefix("dexbase-")
            coinId.startsWith("dex-") -> {
                val rest = coinId.removePrefix("dex-")
                val network = rest.substringBefore("-")
                val address = rest.substringAfter("-")
                if (network.isBlank() || address.isBlank()) null else network to address
            }
            else -> null
        }
        if (direct != null) {
            val pool = topTokenPool(direct.first, direct.second) ?: return null
            return direct.first to pool
        }
        val query = symbol.ifBlank { name }.trim()
        if (query.isBlank()) return null
        return searchMainPool(query)
    }

    private fun topTokenPool(network: String, token: String): String? {
        val url = "https://api.geckoterminal.com/api/v2/networks/$network/tokens/$token/pools?page=1"
        android.util.Log.i("MoonBags", "GeckoTerminal pool lookup network=$network token=$token")
        val body = geckoGet(url)
        val pool = JSONObject(body).optJSONArray("data")?.optJSONObject(0) ?: return null
        val address = poolAddress(pool)
        android.util.Log.i("MoonBags", "GeckoTerminal pool address=$address")
        return address.ifBlank { null }
    }

    private fun searchMainPool(query: String): Pair<String, String>? {
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val url = "https://api.geckoterminal.com/api/v2/search/pools?query=$encoded"
        android.util.Log.i("MoonBags", "GeckoTerminal search query=$query")
        val body = geckoGet(url)
        val data = JSONObject(body).optJSONArray("data") ?: return null
        var best: JSONObject? = null
        var bestReserve = -1.0
        for (index in 0 until data.length()) {
            val row = data.optJSONObject(index) ?: continue
            val reserve = row.optJSONObject("attributes")?.optString("reserve_in_usd")?.toDoubleOrNull() ?: 0.0
            if (reserve > bestReserve) {
                bestReserve = reserve
                best = row
            }
        }
        val row = best ?: return null
        val network = row.optString("id").substringBefore("_")
        val pool = poolAddress(row)
        android.util.Log.i("MoonBags", "GeckoTerminal search network=$network pool=$pool reserve=$bestReserve")
        if (network.isBlank() || pool.isBlank()) return null
        return network to pool
    }

    private fun poolAddress(pool: JSONObject): String {
        val address = pool.optJSONObject("attributes")?.optString("address").orEmpty()
        if (address.isNotBlank()) return address
        return pool.optString("id").substringAfter("_")
    }

    private fun geckoOhlcv(url: String): List<Double> {
        val body = geckoGet(url)
        val list = JSONObject(body).optJSONObject("data")?.optJSONObject("attributes")?.optJSONArray("ohlcv_list") ?: return emptyList()
        val prices = ArrayList<Double>(list.length())
        for (index in list.length() - 1 downTo 0) {
            val close = list.optJSONArray(index)?.optDouble(4) ?: continue
            if (close.isFinite() && close > 0.0) prices.add(close)
        }
        return prices
    }

    private fun geckoGet(url: String): String {
        android.util.Log.i("MoonBags", "GeckoTerminal URL $url")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0")
            .header("Accept", "application/json;version=20230302")
            .get()
            .build()
        HttpClients.okHttp.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            android.util.Log.i("MoonBags", "GeckoTerminal HTTP ${response.code} bytes=${text.length}")
            if (!response.isSuccessful) {
                android.util.Log.i("MoonBags", "GeckoTerminal error body ${text.take(500)}")
                error("GeckoTerminal ${response.code}")
            }
            return text
        }
    }

    fun cmcSparkline(coinId: String, name: String = ""): String {
        val numeric = cmcNumericId(coinId)
        if (numeric.isNotBlank()) {
            val seven = fetchCmcChart(numeric, "7D")
            if (seven.isNotBlank()) return seven
        }
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        if (slug.isBlank()) return ""
        val id = runCatching {
            JSONObject(cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail?slug=$slug"))
                .optJSONObject("data")?.optInt("id") ?: 0
        }.getOrDefault(0)
        if (id <= 0) return ""
        return fetchCmcChart(id.toString(), "7D")
    }

    fun widgetVolume(coinId: String, symbol: String, name: String): Double {
        val listed = runCatching { cmcWidgetFacts(coinId).second }.getOrDefault(0.0)
        if (listed > 0.0) return listed
        return runCatching { dexVolumeByName(symbol, name) }.getOrDefault(0.0)
    }

    fun cmcWidgetFacts(coinId: String): Pair<String, Double> = runCatching {
        if (coinId.startsWith("dex")) {
            return@runCatching "" to dexVolume(coinId)
        }
        val numeric = cmcNumericId(coinId)
        if (numeric.isBlank()) return@runCatching "" to 0.0
        val spark = fetchCmcChart(numeric, "1D").ifBlank { fetchCmcChart(numeric, "7D") }
        val volume = runCatching { cmcQuoteVolume(numeric) }.getOrDefault(0.0)
        spark to volume
    }.getOrDefault("" to 0.0)

    fun logoCandidates(coinId: String, imageUrl: String?): List<String> {
        val urls = linkedSetOf<String>()
        if (!imageUrl.isNullOrBlank()) {
            when {
                imageUrl.startsWith("http") -> urls += imageUrl
                imageUrl.startsWith("//") -> urls += "https:$imageUrl"
            }
        }
        if (coinId.startsWith("cmc-")) {
            val numeric = coinId.removePrefix("cmc-")
            if (numeric.all { it.isDigit() }) urls += "https://s2.coinmarketcap.com/static/img/coins/128x128/$numeric.png"
        }
        CmcIds[coinId]?.let { urls += "https://s2.coinmarketcap.com/static/img/coins/128x128/$it.png" }
        return urls.toList()
    }

    private fun cmcNumericId(coinId: String): String {
        if (coinId.startsWith("dex")) return ""
        if (coinId.startsWith("cmc-")) {
            val numeric = coinId.removePrefix("cmc-")
            return if (numeric.all { it.isDigit() }) numeric else ""
        }
        CmcIds[coinId]?.let { return it.toString() }
        val body = cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail?slug=$coinId")
        val id = JSONObject(body).optJSONObject("data")?.optInt("id") ?: 0
        return if (id > 0) id.toString() else ""
    }

    private fun cmcQuoteVolume(numericId: String): Double {
        val body = cmc("https://api.coinmarketcap.com/data-api/v3/cryptocurrency/detail?id=$numericId")
        val data = JSONObject(body).optJSONObject("data") ?: return 0.0
        val direct = listOf("volume24h", "volume24H", "volumeYesterday", "volume").firstNotNullOfOrNull { key ->
            data.optDouble(key).takeIf { it > 0 }
        }
        if (direct != null) return direct
        val stats = data.optJSONObject("statistics")
        val fromStats = listOf("volume24h", "volume24H", "volumeYesterday", "volume").firstNotNullOfOrNull { key ->
            stats?.optDouble(key)?.takeIf { it > 0 }
        }
        if (fromStats != null) return fromStats
        val quotes = data.optJSONArray("quotes") ?: return 0.0
        for (index in 0 until quotes.length()) {
            val row = quotes.optJSONObject(index) ?: continue
            val value = row.optDouble("volume24h").takeIf { it > 0 }
                ?: row.optDouble("volume24H").takeIf { it > 0 }
                ?: row.optJSONObject("quote")?.optJSONObject("USD")?.optDouble("volume_24h")?.takeIf { it > 0 }
            if (value != null) return value
        }
        return 0.0
    }

    private fun dexVolume(id: String): Double {
        val address = dexAddress(id)
        if (address.isBlank()) return 0.0
        val body = getJson("https://api.dexscreener.com/latest/dex/tokens/$address")
        return bestPairVolume(JSONObject(body).optJSONArray("pairs"), "", "")
    }

    private fun dexVolumeByName(symbol: String, name: String): Double {
        val query = symbol.ifBlank { name }.trim()
        if (query.isBlank()) return 0.0
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val body = getJson("https://api.dexscreener.com/latest/dex/search?q=$encoded")
        return bestPairVolume(JSONObject(body).optJSONArray("pairs"), symbol, name)
    }

    private fun bestPairVolume(pairs: org.json.JSONArray?, symbol: String, name: String): Double {
        if (pairs == null) return 0.0
        var best = 0.0
        for (index in 0 until pairs.length()) {
            val pair = pairs.optJSONObject(index) ?: continue
            if (symbol.isNotBlank() || name.isNotBlank()) {
                val base = pair.optJSONObject("baseToken")
                val pairSymbol = base?.optString("symbol").orEmpty()
                val pairName = base?.optString("name").orEmpty()
                val symbolHit = symbol.isNotBlank() && pairSymbol.equals(symbol, true)
                val nameHit = name.isNotBlank() && pairName.equals(name, true)
                if (!symbolHit && !nameHit) continue
            }
            val volume = jsonAmount(pair.optJSONObject("volume"), "h24")
            if (volume > best) best = volume
        }
        return best
    }

    private fun jsonAmount(obj: org.json.JSONObject?, key: String): Double {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return 0.0
        val raw = obj.opt(key)
        val value = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
        return if (value.isFinite() && value > 0.0) value else 0.0
    }

    private companion object {
        val CmcIds = mapOf(
            "bitcoin" to 1,
            "ethereum" to 1027,
            "tether" to 825,
            "binancecoin" to 1839,
            "solana" to 5426,
            "ripple" to 52,
            "xrp" to 52,
            "usd-coin" to 3408,
            "dogecoin" to 74,
            "cardano" to 2010,
            "tron" to 1958,
            "avalanche-2" to 5805,
            "chainlink" to 1975,
            "polkadot" to 6636,
            "shiba-inu" to 5994,
            "bitcoin-cash" to 1831,
            "litecoin" to 2,
            "uniswap" to 7083,
            "stellar" to 512,
            "cosmos" to 3794,
            "polygon-ecosystem-token" to 28321,
            "matic-network" to 3890,
        )
    }
}

data class CoinStats(
    val price: Double = 0.0,
    val marketCap: Double = 0.0,
    val volume: Double = 0.0,
    val circulating: Double = 0.0,
    val ath: Double = 0.0,
    val rank: Int = 0,
    val mintable: String = "—",
    val holders: String = "—",
    val holdTime: String = "—",
    val activity: String = "—",
    val network: String = "",
    val contract: String = "",
    val prices: List<Double> = emptyList(),
    val caps: List<Double> = emptyList(),
    val candles: List<Ohlc> = emptyList(),
    val error: String = "",
)

data class Ohlc(val open: Double, val high: Double, val low: Double, val close: Double)
