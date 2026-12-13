package com.echelon.eve.fly.wallet

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double

@Serializable
data class JournalEntry(
    val id: Long = 0,
    val date: String = "",
    @SerialName("ref_type") val refType: String = "",
    val amount: Double? = null,
    val balance: Double? = null,
    val description: String? = null,
    @SerialName("first_party_id") val firstPartyId: Long? = null,
    @SerialName("second_party_id") val secondPartyId: Long? = null,
    val reason: String? = null,
)

@Serializable
data class TransactionEntry(
    @SerialName("transaction_id") val transactionId: Long = 0,
    val date: String = "",
    @SerialName("type_id") val typeId: Long = 0,
    val quantity: Int = 0,
    @SerialName("unit_price") val unitPrice: Double = 0.0,
    @SerialName("client_id") val clientId: Long = 0,
    @SerialName("is_buy") val isBuy: Boolean = false,
    @SerialName("location_id") val locationId: Long = 0,
    @SerialName("journal_ref_id") val journalRefId: Long = 0,
)

data class JournalUi(
    val id: Long,
    val date: String,
    val refType: String,
    val amount: Double?,
    val balance: Double?,
    val description: String,
    val positive: Boolean,
)

data class TransactionUi(
    val id: Long,
    val date: String,
    val typeName: String,
    val typeId: Long,
    val quantity: Int,
    val unitPrice: Double,
    val total: Double,
    val clientName: String,
    val isBuy: Boolean,
    val locationName: String,
)

data class WalletUi(
    val pilot: Pilot? = null,
    val balance: Double? = null,
    val journal: List<JournalUi> = emptyList(),
    val transactions: List<TransactionUi> = emptyList(),
    val loading: Boolean = false,
    val note: String? = null,
)

class WalletLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(pilot: Pilot): WalletUi {
        val state = c.pilots.state(pilot)

        val walletOp = state.private?.op("wallet")
        val journalOp = state.private?.op("journal")
        val transactionsOp = state.private?.op("transactions")

        val balance = walletOp?.takeIf { it.permission != false }?.value?.let {
            (it as? JsonPrimitive)?.double
        }

        val journal = journalOp?.takeIf { it.permission != false }?.value?.let {
            runCatching { EchelonJson.decodeFromJsonElement(ListSerializer(JournalEntry.serializer()), it) }.getOrNull()
        } ?: emptyList()

        val transactions = transactionsOp?.takeIf { it.permission != false }?.value?.let {
            runCatching { EchelonJson.decodeFromJsonElement(ListSerializer(TransactionEntry.serializer()), it) }.getOrNull()
        } ?: emptyList()

        val partyIds = journal.flatMap { listOfNotNull(it.firstPartyId, it.secondPartyId) } +
            transactions.map { it.clientId }
        val typeIds = transactions.map { it.typeId }
        val locationIds = transactions.map { it.locationId }.distinct()

        val allIds = (partyIds + typeIds + locationIds).distinct().filter { it > 0 }
        if (allIds.isNotEmpty()) names.resolve(allIds)

        val resolved = names.names.value

        val journalUi = journal.map { entry ->
            JournalUi(
                id = entry.id,
                date = entry.date,
                refType = formatRefType(entry.refType),
                amount = entry.amount,
                balance = entry.balance,
                description = entry.description ?: "",
                positive = (entry.amount ?: 0.0) >= 0,
            )
        }

        val transactionUi = transactions.map { tx ->
            TransactionUi(
                id = tx.transactionId,
                date = tx.date,
                typeName = resolved[tx.typeId] ?: "Type ${tx.typeId}",
                typeId = tx.typeId,
                quantity = tx.quantity,
                unitPrice = tx.unitPrice,
                total = tx.unitPrice * tx.quantity,
                clientName = resolved[tx.clientId] ?: "Pilot ${tx.clientId}",
                isBuy = tx.isBuy,
                locationName = resolved[tx.locationId] ?: "Location ${tx.locationId}",
            )
        }

        if (balance == null && journal.isEmpty() && transactions.isEmpty()) {
            val why = when {
                state.private == null -> "Not synced yet."
                walletOp?.permission == false -> "${pilot.displayName} has not allowed Echelon to read wallet data."
                else -> "No wallet data available."
            }
            return WalletUi(pilot = pilot, note = why)
        }

        return WalletUi(
            pilot = pilot,
            balance = balance,
            journal = journalUi,
            transactions = transactionUi,
        )
    }

    private fun formatRefType(raw: String): String {
        return raw.replace("_", " ").replaceFirstChar { it.uppercase() }
    }
}
