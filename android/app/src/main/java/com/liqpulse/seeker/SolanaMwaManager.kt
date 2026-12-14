package com.liqpulse.seeker

import android.net.Uri
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import com.solana.mobilewalletadapter.clientlib.ConnectionIdentity
import com.solana.mobilewalletadapter.clientlib.MobileWalletAdapter
import com.solana.mobilewalletadapter.clientlib.Solana
import com.solana.mobilewalletadapter.clientlib.TransactionResult
import java.math.BigInteger

object Base58Encoder {
    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private val BASE = BigInteger.valueOf(58)

    fun encode(input: ByteArray): String {
        if (input.isEmpty()) return ""
        var num = BigInteger(1, input)
        val sb = StringBuilder()
        while (num > BigInteger.ZERO) {
            val divRem = num.divideAndRemainder(BASE)
            num = divRem[0]
            sb.append(ALPHABET[divRem[1].toInt()])
        }
        for (b in input) {
            if (b.toInt() == 0) sb.append(ALPHABET[0]) else break
        }
        return sb.reverse().toString()
    }
}

sealed class MwaConnectOutcome {
    data class Success(
        val walletAddress: String,
        val signatureBase58: String,
        val accountLabel: String?
    ) : MwaConnectOutcome()

    data class Error(val message: String) : MwaConnectOutcome()
}

class SolanaMwaManager {
    private val identity = ConnectionIdentity(
        identityUri = Uri.parse("https://pushpal-api-production-9cd9732f.up.railway.app"),
        iconUri = Uri.parse("favicon.ico"),
        identityName = "PushPal"
    )

    private val walletAdapter = MobileWalletAdapter(connectionIdentity = identity).apply {
        blockchain = Solana.Mainnet
    }

    /**
     * Executes a full Solana Mobile Wallet Adapter (MWA 2.0) connect + off-chain message sign flow:
     * 1. Authorizes the user's Solana account (Seed Vault on Seeker, Phantom, Solflare, or Fake Wallet)
     * 2. Requests a safe off-chain detached signature proving ownership for PushPal alert registration
     *    (zero funds transferred, zero on-chain approval risk).
     */
    suspend fun connectAndSign(sender: ActivityResultSender): MwaConnectOutcome {
        return try {
            val result = walletAdapter.transact(sender) { authResult ->
                val account = authResult.accounts.firstOrNull()
                    ?: throw IllegalStateException("No Solana account returned by wallet")
                val pubKeyBytes = account.publicKey
                val address = Base58Encoder.encode(pubKeyBytes)
                val ts = System.currentTimeMillis() / 1000L
                val message = "PushPal Alert Verification\nWallet: $address\nTimestamp: $ts\nRead-only notifications (no funds moved)"
                val signResult = signMessagesDetached(
                    messages = arrayOf(message.toByteArray(Charsets.UTF_8)),
                    addresses = arrayOf(pubKeyBytes)
                )
                val sigBytes = signResult.messages.firstOrNull()?.signatures?.firstOrNull()
                    ?: ByteArray(0)
                Triple(address, Base58Encoder.encode(sigBytes), account.accountLabel)
            }

            when (result) {
                is TransactionResult.Success -> {
                    val (addr, sig, label) = result.payload
                    MwaConnectOutcome.Success(
                        walletAddress = addr,
                        signatureBase58 = sig,
                        accountLabel = label
                    )
                }
                is TransactionResult.NoWalletFound -> {
                    MwaConnectOutcome.Error("No Solana MWA wallet found on device — paste an address below instead")
                }
                is TransactionResult.Failure -> {
                    MwaConnectOutcome.Error(result.e.localizedMessage ?: "Wallet connection cancelled")
                }
            }
        } catch (e: Exception) {
            MwaConnectOutcome.Error(e.localizedMessage ?: "Wallet connection failed")
        }
    }
}
