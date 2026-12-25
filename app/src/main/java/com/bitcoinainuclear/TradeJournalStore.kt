package com.bitcoinainuclear

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Small durable on-device journal. Each market remains keyed by its own symbol.
 * This store records plans/events only; it never invents contract specifications or PnL.
 */
class TradeJournalStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("multi_market_trade_journal", Context.MODE_PRIVATE)

    @Synchronized
    fun plans(): List<TradePlan> = runCatching {
        val array = JSONArray(prefs.getString(KEY_PLANS, "[]") ?: "[]")
        buildList {
            for (i in 0 until array.length()) add(array.getJSONObject(i).toPlan())
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun save(plan: TradePlan) {
        val all = plans().filterNot { it.id == plan.id }.toMutableList()
        all.add(plan)
        prefs.edit().putString(KEY_PLANS, JSONArray().apply {
            all.sortedByDescending { it.createdAtMillis }.forEach { put(it.toJson()) }
        }.toString()).apply()
    }

    @Synchronized
    fun appendEvent(event: TradeEvent) {
        val array = runCatching { JSONArray(prefs.getString(KEY_EVENTS, "[]") ?: "[]") }.getOrDefault(JSONArray())
        array.put(JSONObject().apply {
            put("planId", event.planId); put("market", event.market)
            put("status", event.status.name); put("message", event.message); put("at", event.atMillis)
        })
        while (array.length() > 500) array.remove(0)
        prefs.edit().putString(KEY_EVENTS, array.toString()).apply()
    }

    fun events(): List<TradeEvent> = runCatching {
        val array = JSONArray(prefs.getString(KEY_EVENTS, "[]") ?: "[]")
        buildList {
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                add(TradeEvent(o.getString("planId"), o.getString("market"),
                    TradeStatus.valueOf(o.getString("status")), o.getString("message"), o.getLong("at")))
            }
        }
    }.getOrDefault(emptyList())

    private fun TradePlan.toJson() = JSONObject().apply {
        put("id", id); put("market", market); put("side", side.name)
        put("entry", entry); put("stop", stop); put("target1", target1); put("target2", target2); put("target3", target3)
        put("trigger", trigger.name); put("triggerPrice", triggerPrice); put("invalidationPrice", invalidationPrice)
        put("created", createdAtMillis); put("expires", expiresAtMillis); put("status", status.name)
        put("activated", activatedAtMillis ?: JSONObject.NULL); put("close", closePrice ?: JSONObject.NULL)
        put("notes", JSONArray(notes))
    }

    private fun JSONObject.toPlan(): TradePlan = TradePlan(
        id = getString("id"), market = getString("market"), side = TradeSide.valueOf(getString("side")),
        entry = getDouble("entry"), stop = getDouble("stop"),
        target1 = getDouble("target1"), target2 = getDouble("target2"), target3 = getDouble("target3"),
        trigger = EntryTrigger.valueOf(getString("trigger")), triggerPrice = getDouble("triggerPrice"),
        invalidationPrice = getDouble("invalidationPrice"), createdAtMillis = getLong("created"),
        expiresAtMillis = getLong("expires"), status = TradeStatus.valueOf(getString("status")),
        activatedAtMillis = if (isNull("activated")) null else getLong("activated"),
        closePrice = if (isNull("close")) null else getDouble("close"),
        notes = getJSONArray("notes").let { a -> (0 until a.length()).map { a.getString(it) } }
    )

    companion object {
        private const val KEY_PLANS = "plans_v1"
        private const val KEY_EVENTS = "events_v1"
    }
}
