package org.torahcompanion.app

import android.app.Activity
import com.android.billingclient.api.*
import org.json.JSONArray
import org.json.JSONObject

/** Google Play Billing for Torah Companion Pro. Mirrors the iPhone StoreKit bridge:
 *  the page asks for products / purchase / restore / sync and receives purchase tokens,
 *  which the server verifies with Google. */
class BillingBridge(private val activity: Activity, private val reply: (String, JSONObject) -> Unit) : PurchasesUpdatedListener {
    companion object { const val SUB_ID = "torah_pro" } // one subscription, base plans: weekly / monthly / yearly

    private val client: BillingClient = BillingClient.newBuilder(activity)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()
    private var pendingPurchaseId: String? = null
    private var details: ProductDetails? = null

    private fun kindOf(period: String) = when (period) { "P1Y" -> "yearly"; "P1W" -> "weekly"; else -> "monthly" }

    private fun ready(then: () -> Unit, fail: () -> Unit) {
        if (client.isReady) { then(); return }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(r: BillingResult) { if (r.responseCode == BillingClient.BillingResponseCode.OK) then() else fail() }
            override fun onBillingServiceDisconnected() {}
        })
    }

    private fun loadDetails(done: (ProductDetails?) -> Unit) {
        val p = QueryProductDetailsParams.Product.newBuilder().setProductId(SUB_ID).setProductType(BillingClient.ProductType.SUBS).build()
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(p)).build()) { _, list ->
            details = list.productDetailsList.firstOrNull(); done(details)
        }
    }

    fun products(id: String) = ready({
        loadDetails { d ->
            val rows = JSONArray()
            d?.subscriptionOfferDetails?.forEach { o ->
                val phase = o.pricingPhases.pricingPhaseList.last()
                val kind = kindOf(phase.billingPeriod)
                val row = JSONObject().put("id", "torah.pro." + kind)
                    .put("title", kind.replaceFirstChar { it.uppercase() }).put("price", phase.formattedPrice)
                    .put("period", when (kind) { "yearly" -> "per year"; "weekly" -> "per week"; else -> "per month" })
                    .put("offerToken", o.offerToken)
                rows.put(row)
            }
            reply(id, JSONObject().put("products", rows))
        }
    }, { reply(id, JSONObject().put("error", "load_failed")) })

    fun purchase(id: String, productId: String) = ready({
        loadDetails { d ->
            val want = productId.substringAfterLast('.')
            val offer = d?.subscriptionOfferDetails?.firstOrNull { o -> kindOf(o.pricingPhases.pricingPhaseList.last().billingPeriod) == want }
            if (d == null || offer == null) { reply(id, JSONObject().put("status", "error")); return@loadDetails }
            pendingPurchaseId = id
            val pdp = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).setOfferToken(offer.offerToken).build()
            client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(pdp)).build())
        }
    }, { reply(id, JSONObject().put("status", "error")) })

    override fun onPurchasesUpdated(r: BillingResult, purchases: MutableList<Purchase>?) {
        val id = pendingPurchaseId ?: return
        pendingPurchaseId = null
        when (r.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val p = purchases?.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
                if (p == null) { reply(id, JSONObject().put("status", "pending")); return }
                if (!p.isAcknowledged) client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) {}
                reply(id, JSONObject().put("status", "success").put("token", p.purchaseToken).put("productId", p.products.firstOrNull() ?: SUB_ID))
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> reply(id, JSONObject().put("status", "cancelled"))
            else -> reply(id, JSONObject().put("status", "error"))
        }
    }

    fun entitlements(id: String) = ready({
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { _, list ->
            val arr = JSONArray(); list.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }.forEach { arr.put(it.purchaseToken) }
            reply(id, JSONObject().put("tokens", arr))
        }
    }, { reply(id, JSONObject().put("tokens", JSONArray())) })
}
