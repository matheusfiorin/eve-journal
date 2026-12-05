package com.echelon.eve.fly.contracts

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
data class ContractEntry(
    @SerialName("contract_id") val contractId: Long = 0,
    val type: String = "",
    val status: String = "",
    val availability: String = "",
    @SerialName("issuer_id") val issuerId: Long = 0,
    @SerialName("assignee_id") val assigneeId: Long = 0,
    @SerialName("acceptor_id") val acceptorId: Long = 0,
    @SerialName("date_issued") val dateIssued: String = "",
    @SerialName("date_expired") val dateExpired: String = "",
    @SerialName("date_accepted") val dateAccepted: String? = null,
    @SerialName("date_completed") val dateCompleted: String? = null,
    val price: Double = 0.0,
    val reward: Double = 0.0,
    val collateral: Double = 0.0,
    val volume: Double = 0.0,
    @SerialName("days_to_complete") val daysToComplete: Int = 0,
    @SerialName("start_location_id") val startLocationId: Long = 0,
    @SerialName("end_location_id") val endLocationId: Long = 0,
    @SerialName("for_corporation") val forCorporation: Boolean = false,
    val title: String? = null,
)

data class ContractUi(
    val contractId: Long,
    val type: String,
    val status: String,
    val title: String,
    val issuerName: String,
    val assigneeName: String,
    val acceptorName: String,
    val dateIssued: String,
    val dateExpired: String,
    val price: Double,
    val reward: Double,
    val collateral: Double,
    val volume: Double,
    val startLocation: String,
    val endLocation: String,
    val isOpen: Boolean,
)

data class ContractsUi(
    val pilot: Pilot? = null,
    val outstanding: List<ContractUi> = emptyList(),
    val completed: List<ContractUi> = emptyList(),
    val loading: Boolean = false,
    val note: String? = null,
)

private val ACTIVE_STATUSES = setOf("outstanding", "in_progress")

class ContractsLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(pilot: Pilot): ContractsUi {
        val state = c.pilots.state(pilot)
        val contractsOp = state.private?.op("contracts")

        val contracts = contractsOp?.takeIf { it.permission != false }?.value?.let {
            runCatching { EchelonJson.decodeFromJsonElement(ListSerializer(ContractEntry.serializer()), it) }.getOrNull()
        } ?: emptyList()

        if (contracts.isEmpty()) {
            val why = when {
                state.private == null -> "Not synced yet."
                contractsOp?.permission == false -> "${pilot.displayName} has not allowed Echelon to read contracts."
                else -> "No contract data available. Contracts sync periodically as extras."
            }
            return ContractsUi(pilot = pilot, note = why)
        }

        val characterIds = contracts.flatMap { listOfNotNull(it.issuerId, it.assigneeId, it.acceptorId.takeIf { id -> id > 0 }) }.distinct()
        val locationIds = contracts.flatMap { listOf(it.startLocationId, it.endLocationId) }.distinct().filter { it > 0 }
        val allIds = (characterIds + locationIds).distinct()
        if (allIds.isNotEmpty()) names.resolve(allIds)

        val resolved = names.names.value

        val mapped = contracts.map { entry ->
            ContractUi(
                contractId = entry.contractId,
                type = formatType(entry.type),
                status = formatStatus(entry.status),
                title = entry.title?.takeIf { it.isNotBlank() } ?: formatType(entry.type),
                issuerName = resolved[entry.issuerId] ?: "Pilot ${entry.issuerId}",
                assigneeName = if (entry.assigneeId > 0) resolved[entry.assigneeId] ?: "Pilot ${entry.assigneeId}" else "",
                acceptorName = if (entry.acceptorId > 0) resolved[entry.acceptorId] ?: "Pilot ${entry.acceptorId}" else "",
                dateIssued = entry.dateIssued,
                dateExpired = entry.dateExpired,
                price = entry.price,
                reward = entry.reward,
                collateral = entry.collateral,
                volume = entry.volume,
                startLocation = if (entry.startLocationId > 0) resolved[entry.startLocationId] ?: "Station ${entry.startLocationId}" else "",
                endLocation = if (entry.endLocationId > 0) resolved[entry.endLocationId] ?: "Station ${entry.endLocationId}" else "",
                isOpen = ACTIVE_STATUSES.contains(entry.status),
            )
        }

        return ContractsUi(
            pilot = pilot,
            outstanding = mapped.filter { it.isOpen },
            completed = mapped.filter { !it.isOpen }.sortedByDescending { it.dateIssued },
        )
    }

    private fun formatType(raw: String): String = when (raw) {
        "item_exchange" -> "Item Exchange"
        "auction" -> "Auction"
        "courier" -> "Courier"
        "loan" -> "Loan"
        else -> raw.replace("_", " ").replaceFirstChar { it.uppercase() }
    }

    private fun formatStatus(raw: String): String = when (raw) {
        "outstanding" -> "Outstanding"
        "in_progress" -> "In Progress"
        "finished_issuer", "finished_contractor", "finished" -> "Finished"
        "cancelled" -> "Cancelled"
        "rejected" -> "Rejected"
        "failed" -> "Failed"
        "reversed" -> "Reversed"
        else -> raw.replace("_", " ").replaceFirstChar { it.uppercase() }
    }
}
