package sample

import dev.kensa.Action
import dev.kensa.ActionContext
import dev.kensa.GivensContext
import dev.kensa.StateCollector
import dev.kensa.hamcrest.WithHamcrest
import dev.kensa.junit.KensaTest
import org.hamcrest.Matchers.equalTo
import org.junit.jupiter.api.Test

class DeliveryTest : KensaTest, WithHamcrest {

    private var parcels = 0
    private var delivered = 0

    @Test
    fun deliversAParcel() {
        given(parcelsWaiting(1))
        whenever(aParcelIsDelivered())
        then(theDeliveredCount(), equalTo(1))
    }

    @Test
    fun deliversEveryParcelInTurn() {
        given(parcelsWaiting(2))
        for (i in 1..2) {
            whenever(aParcelIsDelivered())
        }
        then(theDeliveredCount(), equalTo(2))
    }

    @Test
    fun keepsDeliveringUntilTheVanIsEmpty() {
        given(parcelsWaiting(2))
        while (delivered < parcels) {
            whenever(aParcelIsDelivered())
        }
        then(theDeliveredCount(), equalTo(2))
    }

    private fun parcelsWaiting(count: Int) = Action<GivensContext> { parcels = count }

    private fun aParcelIsDelivered() = Action<ActionContext> { delivered++ }

    private fun theDeliveredCount() = StateCollector { delivered }
}
