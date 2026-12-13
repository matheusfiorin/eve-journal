package com.echelon.eve.fly

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.contracts.ContractUi
import com.echelon.eve.fly.contracts.ContractsScreen
import com.echelon.eve.fly.contracts.ContractsUi
import com.echelon.eve.fly.wallet.JournalUi
import com.echelon.eve.fly.wallet.TransactionUi
import com.echelon.eve.fly.wallet.WalletScreen
import com.echelon.eve.fly.wallet.WalletUi
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import org.junit.Rule
import org.junit.Test

/** The pilot's money lists on the shared list screen (CollectionScreen): one phone screen each, lazy, so not tall. */
class PilotListsSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi()

    private val wallet = WalletUi(
        Pilot.Fiofka, balance = 1_234_567_890.12,
        journal = listOf(
            JournalUi(1, "2026-11-18T09:12:00Z", "Bounty prizes", 2_450_000.0, null, "", true),
            JournalUi(2, "2026-11-18T08:40:00Z", "Market transaction", -18_500_000.0, null, "Fiofka bought Venture", false),
            JournalUi(3, "2026-11-17T21:03:00Z", "Player donation", 50_000_000.0, null, "Decxus deposited cash into Fiofka's account", true),
        ),
        transactions = listOf(
            TransactionUi(10, "2026-11-18T08:40:00Z", "Venture", 32880, 1, 18_500_000.0, 18_500_000.0, "Jita trader", isBuy = true, locationName = "Jita IV - Moon 4"),
            TransactionUi(11, "2026-11-17T19:20:00Z", "Fullerite-C50", 30370, 1200, 1_150.0, 1_380_000.0, "Gas buyer", isBuy = false, locationName = "Perimeter"),
        ),
    )

    private fun contract(id: Long, status: String, price: Double = 0.0, reward: Double = 0.0) = ContractUi(
        id, "Item exchange", status, "Gas Cloud Scoop I ×$id", "Fiofka", "", "", "2026-11-18T08:00:00Z", "2026-12-02T08:00:00Z",
        price, reward, 0.0, 5.0, "Jita IV - Moon 4", "Jita IV - Moon 4", isOpen = status == "Outstanding",
    )

    @Test fun wallet() = paparazzi.echelon { WalletScreen(Pilot.Fiofka, wallet) }
    @Test fun walletQuiet() = paparazzi.echelon { WalletScreen(Pilot.Fiofka, WalletUi(Pilot.Fiofka, balance = 12_000.0)) }
    @Test fun walletUnavailable() = paparazzi.echelon { WalletScreen(Pilot.Fiofka, WalletUi(Pilot.Fiofka, note = "Fiofka has not allowed Echelon to read their wallet. Reconnect them in Settings to grant it."), refresh = PilotRefresh(false) {}) }
    @Test fun contracts() = paparazzi.echelon {
        ContractsScreen(Pilot.Fiofka, ContractsUi(Pilot.Fiofka, outstanding = listOf(contract(1, "Outstanding", price = 2_400_000.0), contract(2, "Outstanding", reward = 1_000_000.0)),
            completed = listOf(contract(3, "Finished", price = 900_000.0))))
    }
    @Test fun contractsLoading() = paparazzi.echelon { ContractsScreen(Pilot.Fiofka, ContractsUi(Pilot.Fiofka, loading = true)) }
}
