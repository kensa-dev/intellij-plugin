package sample;

import dev.kensa.Action;
import dev.kensa.ActionContext;
import dev.kensa.GivensContext;
import dev.kensa.StateCollector;
import dev.kensa.hamcrest.WithHamcrest;
import dev.kensa.junit.KensaTest;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.equalTo;

// Its test is reported under CardCheckoutTest, but the mark lands here, in the declaring class.
abstract class BaseCheckoutTest implements KensaTest, WithHamcrest {

    protected String method;
    private String receipt;

    @Test
    void checksOut() {
        given(aPaymentMethod());
        switch (method) {
            case "card": whenever(theBasketIsPaid()); break;
            default: whenever(theBasketIsPaid()); break;
        }
        then(theReceipt(), equalTo("paid by " + method));
    }

    protected abstract Action<GivensContext> aPaymentMethod();

    private Action<ActionContext> theBasketIsPaid() {
        return context -> receipt = "paid by " + method;
    }

    private StateCollector<String> theReceipt() {
        return context -> receipt;
    }
}
