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
import static com.ironman.model.UserRole.washer;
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
 * Section 1 of REQUIREMENTS.md once more, written down on its own: what the roles may do as long as the owner has ticked
 * nothing else, see RolesTest for the rest. A new address without a line here
 * fails, and so does every change of who may use an address, until somebody says here that it is meant.
 */
class RightsTest extends ApiTest {
  private static final Set<UserRole> NOBODY_ASKED = Set.of();
  private static final Set<UserRole> EVERYBODY_SIGNED_IN = Set.of(customer, delivery_man, shift_lead, stain_expert,
      ironer, packer, washer, operations_admin, accounts_admin, owner);
  static final Map<Set<UserRole>, String> TABLE = new LinkedHashMap<>();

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
        POST /auth/app/login
        POST /auth/app/register
        POST /auth/app/refresh
        POST /auth/app/logout
        POST /location/by-key
        POST /location/by-key/later
        POST /location/by-key/blocked
        GET /services/categories
        GET /services/clothing-types
        GET /services/areas
        GET /services/pricing
        GET /services/pricing/{categoryId}/{clothingTypeId}
        GET /services/numbers
        GET /services/slots
        GET /services/landing
        GET /services/shop
        GET /services/shop/logos/{id}
        GET /services/policies/{name}
        GET /services/landing/pictures/{id}
        GET /tracking/{orderNumber}
        POST /payment-webhooks/{provider}/settlements
        """);
    TABLE.put(EVERYBODY_SIGNED_IN, """
        POST /auth/send-verification
        POST /auth/verify-email
        POST /users/me/push-token
        GET /users/me
        PUT /users/me
        PUT /users/me/password
        PUT /users/me/language
        GET /users/me/sessions
        DELETE /users/me/sessions
        GET /notifications
        GET /photos/{id}
        PUT /notifications/{id}/read
        PUT /notifications/read-all
        """);
    TABLE.put(Set.of(customer), """
        GET /users/me/addresses
        POST /users/me/addresses
        PUT /users/me/addresses/{id}
        DELETE /users/me/addresses/{id}
        GET /coupons/active
        GET /coupons/used
        POST /orders
        POST /users/me/delete
        POST /orders/{id}/payments/bkash
        GET /orders/issues/mine
        POST /orders/{id}/review
        GET /users/me/credits
        """);
    TABLE.put(Set.of(customer, operations_admin, owner), """
        POST /orders/quote
        PUT /orders/{id}/cancel
        PATCH /orders/{id}/reschedule
        POST /orders/{id}/questions/{question}/answer
        POST /orders/{id}/rest-later
        POST /orders/{id}/stop-answer
        POST /orders/{id}/issues
        PUT /orders/issues/{id}/worth
        PUT /orders/issues/{id}/answer
        POST /orders/issues/{id}/photos
        GET /location/orders/{orderId}
        GET /location/orders/{orderId}/stream
        """);
    TABLE.put(Set.of(customer, operations_admin, accounts_admin, owner), """
        GET /orders/search
        GET /orders/{id}/tracking
        GET /orders/{id}/issues
        GET /orders/{id}/review
        GET /orders/{id}/payments
        GET /orders/{id}/refunds
        GET /orders/{id}/receipt
        POST /orders/{id}/send-receipt
        """);
    TABLE.put(Set.of(customer, delivery_man, operations_admin, accounts_admin, owner), """
        GET /orders/{id}
        GET /orders/{id}/items
        """);
    TABLE.put(Set.of(delivery_man, operations_admin, owner), """
        POST /orders/{id}/pay-later-question
        """);
    TABLE.put(Set.of(delivery_man, owner), """
        POST /delivery/location
        POST /delivery/location/key
        POST /delivery/location/day-key
        POST /delivery/location/blocked
        GET /delivery/stops
        GET /delivery/stops/{id}
        POST /delivery/stops/{id}/on-my-way
        POST /delivery/stops/{id}/one-step-back
        POST /delivery/stops/{id}/arrived
        POST /delivery/stops/{id}/nobody-home
        POST /delivery/stops/{id}/count
        POST /delivery/stops/{id}/handover
        POST /delivery/stops/{id}/not-paid
        GET /delivery/cash
        PUT /delivery/cash/envelopes/{id}/answer
        POST /delivery/cash/envelopes
        POST /location/me
        """);
    TABLE.put(Set.of(shift_lead, owner), """
        GET /shop/limits
        PUT /shop/limits/usual
        PUT /shop/limits/days/{day}
        PUT /shop/limits/services/{id}
        GET /shop/bags
        POST /shop/bags/{number}/receive
        GET /shop/bags/just-received
        POST /shop/orders/{id}/received/undo
        GET /shop/board
        POST /shop/orders/{id}/pieces
        GET /shop/orders/just-opened
        POST /shop/orders/{id}/pieces/undo
        POST /shop/parts/{id}/next
        POST /shop/parts/{id}/back
        PUT /shop/parts/{id}/ironer
        PUT /shop/pieces/{id}/tag
        POST /shop/orders/{id}/finished
        """);
    TABLE.put(Set.of(washer, owner), """
        GET /shop/washing
        GET /shop/washing/just-done
        POST /shop/parts/{id}/wash
        POST /shop/parts/{id}/washed
        POST /shop/parts/{id}/washed/undo
        """);
    TABLE.put(Set.of(ironer, owner), """
        GET /shop/my-work
        GET /shop/my-work/just-done
        POST /shop/parts/{id}/ironed
        POST /shop/parts/{id}/ironed/undo
        GET /shop/my-count
        GET /shop/my-count/day
        """);
    TABLE.put(Set.of(delivery_man, shift_lead, stain_expert, ironer, packer, washer, operations_admin, accounts_admin, owner), """
        GET /users/me/wages
        PUT /users/me/wages/{id}
        GET /users/me/pay-cuts
        PUT /users/me/pay-cuts/{id}
        """);
    TABLE.put(Set.of(shift_lead, stain_expert, ironer, packer, washer, owner), """
        GET /shop/single-pieces
        GET /shop/ironers
        GET /shop/tags/{number}
        GET /shop/pieces/{id}
        POST /shop/pieces/{id}/missing
        GET /shop/orders
        POST /shop/pieces/{id}/condition
        POST /shop/pieces/{id}/photos
        POST /shop/pieces/{id}/condition/{conditionId}/wrong
        POST /shop/pieces/{id}/photos/{photoId}/wrong
        """);
    TABLE.put(Set.of(shift_lead, stain_expert, ironer, washer, owner), """
        POST /shop/pieces/{id}/done
        POST /shop/pieces/{id}/done/undo
        GET /shop/single-pieces/just-done
        """);
    TABLE.put(Set.of(shift_lead, stain_expert, owner), """
        GET /shop/stains
        GET /shop/stains/just-done
        POST /shop/parts/{id}/cleaned
        POST /shop/parts/{id}/cleaned/undo
        POST /shop/pieces/{id}/question
        POST /shop/pieces/{id}/refuse
        """);
    TABLE.put(Set.of(shift_lead, operations_admin, owner), """
        GET /shop/places
        """);
    TABLE.put(Set.of(shift_lead, packer, accounts_admin, owner), """
        GET /shop/ironing
        GET /shop/ironing/{ironerId}
        """);
    TABLE.put(Set.of(packer, shift_lead, owner), """
        GET /shop/checks
        GET /shop/checks/just-done
        GET /shop/checks/just-sent-back
        POST /shop/pieces/{id}/send-back/undo
        GET /shop/orders/{id}
        POST /shop/parts/{id}/check
        POST /shop/parts/{id}/here
        POST /shop/parts/{id}/ready/undo
        POST /shop/pieces/{id}/found
        GET /shop/missing-pieces
        POST /shop/pieces/{id}/accept
        POST /shop/pieces/{id}/send-back
        POST /shop/ironing/checks/{id}/correct
        GET /shop/parcels
        POST /shop/orders/{id}/hand-out
        POST /shop/orders/{id}/take-back
        """);
    TABLE.put(Set.of(operations_admin, accounts_admin, owner), """
        GET /admin/orders/notes
        GET /admin/orders/{id}/notes
        GET /admin/orders/{id}/history
        GET /admin/orders/{id}/messages
        GET /admin/reports/summary
        POST /admin/notifications/broadcast
        GET /admin/notifications/roles
        GET /admin/landing
        PUT /admin/landing/hero
        POST /admin/landing/slides
        PUT /admin/landing/slides/{id}
        POST /admin/landing/announcements
        PUT /admin/landing/announcements/{id}
        POST /admin/landing/pictures
        POST /admin/orders/{id}/credits
        PUT /admin/credits/{id}/strike-out
        """);
    TABLE.put(Set.of(operations_admin, owner), """
        POST /admin/orders/{id}/notes
        GET /admin/orders/{id}/extra-pieces
        POST /admin/orders/{id}/extra-pieces
        GET /admin/orders/{id}/never-came
        POST /admin/orders/{id}/never-came
        GET /admin/areas
        POST /admin/areas
        PUT /admin/areas/{id}
        PUT /admin/windows/{id}
        POST /admin/windows
        GET /admin/stops
        GET /admin/stops/nobody
        GET /admin/phones
        PUT /admin/phones/taps/{id}/settle
        PUT /admin/stops/delivery-man
        GET /admin/audit/order-tracking
        GET /location/all
        GET /admin/messages
        PUT /admin/messages/{id}/told
        GET /admin/customers
        GET /admin/customers/{id}
        POST /admin/customers
        POST /admin/customers/{id}/addresses
        PUT /admin/customers/{id}/name
        POST /admin/customers/{id}/quote
        POST /admin/customers/{id}/orders
        GET /admin/issues
        PUT /admin/issues/{id}/proposal
        POST /admin/issues/{id}/question
        GET /admin/problems
        POST /admin/pieces/{id}/told
        POST /admin/orders/{id}/stop
        GET /admin/orders/{id}/count
        POST /admin/orders/{id}/count
        POST /admin/orders/{id}/count/total
        GET /admin/staff
        GET /admin/roles
        GET /admin/staff/{id}/reviews
        GET /admin/staff/{id}/rating
        POST /auth/admin/create-staff
        PUT /auth/admin/staff/{id}
        PUT /auth/admin/staff/{id}/activate
        PUT /auth/admin/staff/{id}/deactivate
        PUT /auth/admin/staff/{id}/reset-password
        """);
    TABLE.put(Set.of(accounts_admin, owner), """
        GET /admin/history
        GET /admin/numbers
        PUT /admin/numbers
        GET /admin/pricing/clothes
        POST /admin/pricing/clothes
        PUT /admin/pricing/clothes/{id}
        GET /admin/pricing/services
        POST /admin/pricing/services
        PUT /admin/pricing/services/{id}
        POST /admin/pricing
        GET /admin/pricing/history
        PUT /admin/pricing/{id}/end
        GET /payments
        PUT /payments/{id}/verify
        PUT /payments/{id}/not-found
        PUT /payments/{id}/strike-out
        POST /payments/orders/{orderId}
        GET /admin/ironing-rates
        GET /admin/cash
        GET /admin/cash/envelopes/{id}/payments
        PUT /admin/cash/envelopes/{id}/count
        PUT /admin/cash/envelopes/{id}/recount
        PUT /admin/cash/envelopes/{id}/explain
        POST /admin/cash/change
        POST /admin/cash/transfers
        PUT /admin/cash/days/{day}/close
        GET /admin/money
        GET /admin/expenses
        POST /admin/expenses
        GET /admin/expenses/kinds
        GET /admin/expenses/people
        PUT /admin/expenses/{id}/strike-out
        GET /admin/wages
        POST /admin/wages
        GET /admin/refunds
        POST /admin/orders/{id}/refunds
        PUT /admin/refunds/{id}/strike-out
        POST /admin/issues/{id}/payments
        GET /admin/pay-cuts
        """);
    TABLE.put(Set.of(owner), """
        GET /auth/admin/staff/{id}/history
        GET /admin/ways
        GET /admin/ways/{deliveryMan}
        GET /notifications/choices
        PUT /notifications/choices
        PUT /admin/ways/rule
        POST /admin/roles
        PUT /admin/roles/{id}
        PUT /admin/orders/{id}/pay-later
        PUT /admin/issues/{id}/decision
        PUT /admin/issues/{id}/withdraw
        GET /admin/decisions
        POST /admin/pay-cuts
        PUT /admin/pay-cuts/{id}
        PUT /admin/ironing-rates/{clothingTypeId}
        POST /admin/cash/men/{id}/take-off
        GET /admin/coupons
        POST /admin/coupons
        PUT /admin/coupons/{id}
        DELETE /admin/coupons/{id}
        GET /admin/shop
        PUT /admin/shop
        POST /admin/shop/logo
        GET /admin/shop/texts
        PUT /admin/shop/texts
        GET /admin/shop/messages
        PUT /admin/shop/messages
        GET /admin/shop/lists
        POST /admin/shop/lists/{list}
        PUT /admin/shop/lists/{list}/{code}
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

  private static void note(ArrayList<String> wrong, String address, String who, int expected, int status) {
    if (status != expected) {
      wrong.add(address + " for " + who + ": " + status + " instead of " + expected);
    }
  }

  private static Set<UserRole> allowed(Right right) {
    var roles = EnumSet.noneOf(UserRole.class);
    Stream.of(UserRole.values()).filter(right::isStandardFor).forEach(roles::add);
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
