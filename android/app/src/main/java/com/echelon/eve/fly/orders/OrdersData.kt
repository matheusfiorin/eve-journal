package com.echelon.eve.fly.orders

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
data class OrderEntry(
    @SerialName("order_id") val orderId: Long = 0,
    @SerialName("type_id") val typeId: Long = 0,
    @SerialName("location_id") val locationId: Long = 0,
    @SerialName("region_id") val regionId: Long = 0,
    @SerialName("is_buy_order") val isBuyOrder: Boolean = false,
    val price: Double = 0.0,
    @SerialName("volume_remain") val volumeRemain: Int = 0,
    @SerialName("volume_total") val volumeTotal: Int = 0,
    val issued: String = "",
    val duration: Int = 0,
    val range: String = "",
    val escrow: Double? = null,
)

@Serializable
data class OrderHistoryEntry(
    @SerialName("order_id") val orderId: Long = 0,
    @SerialName("type_id") val typeId: Long = 0,
    @SerialName("location_id") val locationId: Long = 0,
    @SerialName("region_id") val regionId: Long = 0,
    @SerialName("is_buy_order") val isBuyOrder: Boolean = false,
    val price: Double = 0.0,
    @SerialName("volume_remain") val volumeRemain: Int = 0,
    @SerialName("volume_total") val volumeTotal: Int = 0,
    val issued: String = "",
    val duration: Int = 0,
    val state: String = "",
)

data class OrderUi(
    val orderId: Long,
    val typeName: String,
    val typeId: Long,
    val locationName: String,
    val isBuy: Boolean,
    val price: Double,
    val volumeRemain: Int,
    val volumeTotal: Int,
    val issued: String,
    val expiresMillis: Long,
    val range: String,
    val escrow: Double?,
)

data class OrderHistoryUi(
    val orderId: Long,
    val typeName: String,
    val typeId: Long,
    val locationName: String,
    val isBuy: Boolean,
    val price: Double,
    val volumeRemain: Int,
    val volumeTotal: Int,
    val issued: String,
    val state: String,
)

data class OrdersUi(
    val pilot: Pilot? = null,
    val buyOrders: List<OrderUi> = emptyList(),
    val sellOrders: List<OrderUi> = emptyList(),
    val history: List<OrderHistoryUi> = emptyList(),
    val totalEscrow: Double = 0.0,
    val totalSellValue: Double = 0.0,
    val loading: Boolean = false,
    val note: String? = null,
)

class OrdersLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(pilot: Pilot): OrdersUi {
        val state = c.pilots.state(pilot)

        val ordersOp = state.private?.op("orders")
        val historyOp = state.private?.op("orderHistory")

        val orders = ordersOp?.takeIf { it.permission != false }?.value?.let {
            runCatching { EchelonJson.decodeFromJsonElement(ListSerializer(OrderEntry.serializer()), it) }.getOrNull()
        } ?: emptyList()

        val historyEntries = historyOp?.takeIf { it.permission != false }?.value?.let {
            runCatching { EchelonJson.decodeFromJsonElement(ListSerializer(OrderHistoryEntry.serializer()), it) }.getOrNull()
        } ?: emptyList()

        val typeIds = (orders.map { it.typeId } + historyEntries.map { it.typeId }).distinct()
        val locationIds = (orders.map { it.locationId } + historyEntries.map { it.locationId }).distinct()
        val allIds = (typeIds + locationIds).filter { it > 0 }
        if (allIds.isNotEmpty()) names.resolve(allIds)

        val resolved = names.names.value

        val openOrders = orders.map { o ->
            val issuedMillis = runCatching { java.time.Instant.parse(o.issued).toEpochMilli() }.getOrDefault(0L)
            OrderUi(
                orderId = o.orderId,
                typeName = resolved[o.typeId] ?: "Type ${o.typeId}",
                typeId = o.typeId,
                locationName = resolved[o.locationId] ?: "Station ${o.locationId}",
                isBuy = o.isBuyOrder,
                price = o.price,
                volumeRemain = o.volumeRemain,
                volumeTotal = o.volumeTotal,
                issued = o.issued,
                expiresMillis = issuedMillis + o.duration.toLong() * 86_400_000L,
                range = formatRange(o.range),
                escrow = o.escrow,
            )
        }

        val history = historyEntries.map { h ->
            OrderHistoryUi(
                orderId = h.orderId,
                typeName = resolved[h.typeId] ?: "Type ${h.typeId}",
                typeId = h.typeId,
                locationName = resolved[h.locationId] ?: "Station ${h.locationId}",
                isBuy = h.isBuyOrder,
                price = h.price,
                volumeRemain = h.volumeRemain,
                volumeTotal = h.volumeTotal,
                issued = h.issued,
                state = formatState(h.state),
            )
        }

        if (orders.isEmpty() && historyEntries.isEmpty()) {
            val why = when {
                state.private == null -> "Not synced yet."
                ordersOp?.permission == false -> "${pilot.displayName} has not allowed Echelon to read market orders."
                else -> "No market order data available. Orders sync periodically as extras."
            }
            return OrdersUi(pilot = pilot, note = why)
        }

        val buys = openOrders.filter { it.isBuy }.sortedByDescending { it.price }
        val sells = openOrders.filter { !it.isBuy }.sortedByDescending { it.price }

        return OrdersUi(
            pilot = pilot,
            buyOrders = buys,
            sellOrders = sells,
            history = history,
            totalEscrow = buys.mapNotNull { it.escrow }.sum(),
            totalSellValue = sells.sumOf { it.price * it.volumeRemain },
        )
    }

    private fun formatRange(raw: String): String = when (raw) {
        "station" -> "Station"
        "region" -> "Region"
        "solarsystem" -> "System"
        else -> raw.replace("_", " ").let { r ->
            r.toIntOrNull()?.let { "$it jumps" } ?: r.replaceFirstChar { it.uppercase() }
        }
    }

    private fun formatState(raw: String): String = when (raw) {
        "cancelled" -> "Cancelled"
        "expired" -> "Expired"
        "character_deleted" -> "Deleted"
        else -> raw.replace("_", " ").replaceFirstChar { it.uppercase() }
    }
}
