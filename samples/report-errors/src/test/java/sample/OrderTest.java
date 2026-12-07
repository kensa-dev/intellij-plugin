package sample;

import dev.kensa.Action;
import dev.kensa.ActionContext;
import dev.kensa.GivensContext;
import dev.kensa.StateCollector;
import dev.kensa.hamcrest.WithHamcrest;
import dev.kensa.junit.KensaTest;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.equalTo;

class OrderTest implements KensaTest, WithHamcrest {

    private String customer;
    private int orders;

    @Test
    void placesAnOrder() {
        given(aCustomerNamed("Kensa"));
        whenever(anOrderIsPlaced());
        then(theOrderCount(), equalTo(1));
    }

    @Test
    void placesSeveralOrders() {
        given(aCustomerNamed("Kensa"));
        for (int i = 0; i < 3; i++) {
            whenever(anOrderIsPlaced());
        }
        then(theOrderCount(), equalTo(3));
    }

    @Test
    void recoversFromAFailedOrder() {
        given(aCustomerNamed("Kensa"));
        try {
            whenever(anOrderIsPlaced());
        } catch (RuntimeException e) {
            whenever(anOrderIsPlaced());
        }
        then(theOrderCount(), equalTo(1));
    }

    @Test
    void aLocalVariableRendersSince104() {
        given(aCustomerNamed("Kensa"));
        int expected = 1;
        whenever(anOrderIsPlaced());
        then(theOrderCount(), equalTo(expected));
    }

    private Action<GivensContext> aCustomerNamed(String name) {
        return context -> customer = name;
    }

    private Action<ActionContext> anOrderIsPlaced() {
        return context -> orders++;
    }

    private StateCollector<Integer> theOrderCount() {
        return context -> orders;
    }
}
