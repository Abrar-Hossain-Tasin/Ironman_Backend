package com.ironman.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The ticks of a role say the same as the table of REQUIREMENTS.md, as long as the owner has changed nothing. */
class WorkListTest {
  private static final Set<Right> EVERYBODY_HERE = EnumSet.of(Right.OWN_ACCOUNT, Right.OWN_PAY);

  @ParameterizedTest
  @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = {"customer", "owner", "staff"})
  void theTicksOfARoleGiveExactlyItsStandard(UserRole role) {
    var rights = EnumSet.copyOf(EVERYBODY_HERE);
    rights.addAll(WorkList.withWhatItBrings(WorkList.standardOf(role)));
    assertThat(rights).isEqualTo(Right.standardOf(role));
  }

  /** A new right has to be ticked by somebody, come along with something, or stay with the owner on purpose. */
  @Test
  void noRightIsForgotten() {
    var reached = EnumSet.copyOf(EVERYBODY_HERE);
    WorkList.all().forEach(work -> {
      reached.add(work.right());
      reached.addAll(work.brings());
    });
    assertThat(EnumSet.complementOf(reached)).containsExactlyInAnyOrder(Right.OPEN, Right.BOOK, Right.DELETE_ACCOUNT, Right.ADMIN_ACCOUNTS);
  }

  @Test
  void whatATickBringsComesAlongCompletely() {
    WorkList.all().forEach(work -> assertThat(work.brings()).as(work.right().name()).containsAll(WorkList.withWhatItBrings(work.brings())));
    assertThat(WorkList.withWhatItBrings(Set.of(Right.IRON))).containsExactlyInAnyOrder(Right.IRON, Right.SHOP_WORK, Right.FINISH_PIECE, Right.SEE_PHOTO);
  }

  /** Nobody gives out work of the office by mistake, because it came along with something harmless. */
  @Test
  void workOfTheShopBringsNothingFromTheOffice() {
    WorkList.all().stream().filter(work -> !work.isOnlyFromTheOwner()).forEach(work ->
        assertThat(WorkList.isOnlyFromTheOwner(work.brings())).as(work.right().name()).isFalse());
  }
}
