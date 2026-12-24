package com.ironman;

import static com.ironman.model.UserRole.accounts_admin;
import static com.ironman.model.UserRole.customer;
import static com.ironman.model.UserRole.delivery_man;
import static com.ironman.model.UserRole.ironer;
import static com.ironman.model.UserRole.operations_admin;
import static com.ironman.model.UserRole.owner;
import static com.ironman.model.UserRole.packer;
import static com.ironman.model.UserRole.shift_lead;
import static com.ironman.model.UserRole.stain_expert;
import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.config.Right;
import com.ironman.config.RightsCheck;
import com.ironman.model.UserRole;
import com.ironman.support.Api;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Section 1 of REQUIREMENTS.md once more, written down on its own. A new address without a line here
 * fails, and so does every change of who may use an address, until somebody says here that it is meant.
 */
class RightsTest extends ApiTest {
  private static final Set<UserRole> NOBODY_ASKED = Set.of();
  private static final Set<UserRole> EVERYBODY_SIGNED_IN = Set.of(customer, delivery_man, shift_lead, stain_expert,
      ironer, packer, operations_admin, accounts_admin, owner);
  private static final Map<Set<UserRole>, String> TABLE = new LinkedHashMap<>();

  static {
    TABLE.put(NOBODY_ASKED, """
        GET /health
        GET /auth/csrf
        POST /auth/login
        POST /auth/refresh
        POST /auth/logout
        POST /auth/phone-code
        POST /auth/register
        POST /auth/forgot-password
        POST /auth/reset-password
        GET /services/categories
        GET /services/clothing-types
        GET /services/areas
        GET /services/pricing
        GET /services/pricing/{categoryId}/{clothingTypeId}
        GET /services/slots
        GET /tracking/{orderNumber}
        POST /payment-webhooks/{provider}/settlements
        """);
    TABLE.put(EVERYBODY_SIGNED_IN, """
        POST /auth/send-verification
        POST /auth/verify-email
        GET /users/me
        PUT /users/me
        PUT /users/me/password
        GET /users/me/sessions
        DELETE /users/me/sessions
        GET /notifications
        PUT /notifications/{id}/read
        PUT /notifications/read-all
        """);
    TABLE.put(Set.of(customer), """
        GET /users/me/addresses
        POST /users/me/addresses
        PUT /users/me/addresses/{id}
        DELETE /users/me/addresses/{id}
        GET /coupons/active
        POST /orders
        POST /orders/{id}/payments/bkash
        PATCH /orders/{id}/customer-payment-confirm
        POST /orders/{id}/issues
        GET /orders/issues/mine
        POST /orders/{id}/review
        """);
    TABLE.put(Set.of(customer, operations_admin, owner), """
        POST /orders/quote
        PUT /orders/{id}/cancel
        PATCH /orders/{id}/reschedule
        GET /location/orders/{orderId}
        GET /location/orders/{orderId}/stream
        """);
    TABLE.put(Set.of(customer, operations_admin, accounts_admin, owner), """
        GET /orders
        GET /orders/search
        GET /orders/{id}/tracking
        GET /orders/{id}/issues
        GET /orders/{id}/review
        GET /orders/{id}/refunds
        POST /orders/{id}/send-receipt
        """);
    TABLE.put(Set.of(customer, delivery_man, operations_admin, accounts_admin, owner), """
        GET /orders/{id}
        GET /orders/{id}/items
        GET /orders/{id}/payments
        GET /orders/{id}/payment-status
        GET /orders/{id}/receipt
        """);
    TABLE.put(Set.of(delivery_man, owner), """
        GET /delivery/assignments
        PUT /delivery/assignments/{id}/accept
        PUT /delivery/assignments/{id}/start
        PUT /delivery/assignments/{id}/complete
        PUT /delivery/assignments/{id}/reconcile
        PATCH /delivery/assignments/{id}/fail
        POST /delivery/payments
        POST /delivery/location
        POST /location/me
        GET /delivery/earnings
        PATCH /orders/{id}/delivery-payment-confirm
        """);
    TABLE.put(Set.of(shift_lead, stain_expert, ironer, packer, owner), """
        GET /worker/assignments
        PUT /worker/assignments/{id}/start
        PUT /worker/assignments/{id}/complete
        PUT /worker/assignments/batch-complete
        """);
    TABLE.put(Set.of(operations_admin, accounts_admin, owner), """
        GET /admin/orders
        GET /admin/reports/summary
        POST /admin/notifications/broadcast
        """);
    TABLE.put(Set.of(operations_admin, owner), """
        PUT /admin/orders/{id}/status
        POST /admin/orders/{id}/assign
        GET /admin/orders/assignments
        GET /admin/orders/staff
        GET /admin/assignments
        GET /admin/audit/order-tracking
        GET /location/all
        GET /admin/customers
        GET /admin/customers/{id}
        GET /admin/issues
        PATCH /admin/issues/{id}
        GET /admin/staff
        GET /admin/staff/{id}/reviews
        GET /admin/staff/{id}/rating
        POST /auth/admin/create-staff
        PUT /auth/admin/staff/{id}
        PUT /auth/admin/staff/{id}/activate
        PUT /auth/admin/staff/{id}/deactivate
        PUT /auth/admin/staff/{id}/reset-password
        """);
    TABLE.put(Set.of(accounts_admin, owner), """
        POST /admin/pricing
        GET /admin/pricing/history
        PUT /admin/pricing/{id}/end
        GET /payments
        GET /payments/reconciliation
        GET /payments/audit
        GET /payments/webhook-events
        GET /payments/orders/{orderId}
        GET /payments/staff/{staffId}
        PUT /payments/{id}/verify
        POST /payments/webhook-events/{id}/retry
        GET /admin/refunds
        POST /admin/refunds/orders/{orderId}
        PUT /admin/refunds/{id}/process
        PUT /admin/refunds/{id}/fail
        """);
    TABLE.put(Set.of(owner), """
        GET /auth/admin/staff/{id}/history
        GET /admin/coupons
        POST /admin/coupons
        PUT /admin/coupons/{id}
        DELETE /admin/coupons/{id}
        """);
  }

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping addresses;

  @Test
  void everyAddressSaysWhoMayUseIt() {
    var real = new TreeMap<String, Set<UserRole>>();
    addresses.getHandlerMethods().forEach((mapping, method) -> {
      if (method.getBeanType().getPackageName().startsWith("com.ironman")) {
        var right = RightsCheck.neededFor(method);
        var roles = right == Right.OPEN ? NOBODY_ASKED : allowed(right);
        mapping.getMethodsCondition().getMethods().forEach(verb ->
            mapping.getPatternValues().forEach(path -> real.put(verb + " " + path.replaceFirst("^/api/v1", ""), roles)));
      }
    });
    assertThat(real).containsExactlyInAnyOrderEntriesOf(wanted());
  }

  @Test
  void theBackendItselfRefusesEverybodyElse() {
    var stranger = visitor();
    var wrong = new ArrayList<String>();
    var people = new LinkedHashMap<UserRole, Api>();
    EVERYBODY_SIGNED_IN.forEach(role -> people.put(role, role == customer ? customer().api() : staff(role).api()));
    wanted().forEach((address, roles) -> {
      if (roles.isEmpty()) {
        return; // the tests of signing in, prices, tracking and payment companies use these
      }
      String verb = address.split(" ")[0];
      String path = address.split(" ")[1].replaceAll("\\{\\w+}", UUID.randomUUID().toString());
      note(wrong, address, "a visitor", 401, stranger.send(verb, path, null).status());
      people.forEach((role, api) -> {
        int status = api.send(verb, path, null).status();
        if (roles.contains(role) ? status == 401 || status == 403 || status >= 500 : status != 403) {
          note(wrong, address, role.name(), roles.contains(role) ? 200 : 403, status);
        }
      });
    });
    assertThat(wrong).isEmpty();
  }

  /** Without a screen, so also without a sign-in. */
  @Test
  void aWasherHasNoRightAtAll() {
    assertThat(Right.of(UserRole.washer)).containsExactly(Right.OPEN);
  }

  private static void note(ArrayList<String> wrong, String address, String who, int expected, int status) {
    if (status != expected) {
      wrong.add(address + " for " + who + ": " + status + " instead of " + expected);
    }
  }

  private static Set<UserRole> allowed(Right right) {
    var roles = EnumSet.noneOf(UserRole.class);
    Stream.of(UserRole.values()).filter(right::allows).forEach(roles::add);
    return roles;
  }

  private static Map<String, Set<UserRole>> wanted() {
    var wanted = new TreeMap<String, Set<UserRole>>();
    TABLE.forEach((roles, addresses) -> addresses.lines().forEach(address -> {
      if (wanted.put(address, roles) != null) {
        throw new IllegalStateException(address + " is there twice");
      }
    }));
    return wanted;
  }
}
