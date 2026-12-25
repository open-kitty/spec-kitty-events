package org.speckitty.missionstatus.domain.readmodel.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.readmodel.cursor.InvalidPageCursor;
import org.speckitty.missionstatus.domain.readmodel.cursor.PageCursor;
import org.speckitty.missionstatus.domain.readmodel.overview.Fixtures;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;

/** The listing order and its paging (#418: missionId descending; the cursor is the last id). */
class PagerTest {

  private static List<String> ids(MissionPage page) {
    return page.items().stream().map(o -> o.missionId().value()).toList();
  }

  private static List<MissionOverview> five() {
    return Fixtures.overviews("", "", "", "", "");
  }

  @Test
  void theOrderIsMissionIdDescendingWhateverTheOrderGiven() {
    List<MissionOverview> shuffled = new ArrayList<>(five());
    Collections.shuffle(shuffled, new java.util.Random(7));
    MissionPage page = Pager.page(shuffled, 50, null);
    assertThat(ids(page)).containsExactly(Fixtures.ulid(5), Fixtures.ulid(4), Fixtures.ulid(3), Fixtures.ulid(2), Fixtures.ulid(1));
    assertThat(page.nextPageCursor()).isNull();
    assertThat(page.missionCount()).isEqualTo(5);
    assertThat(page.pageSize()).isEqualTo(50);
  }

  @Test
  void pagingWithPageSizeOneYieldsEveryMissionExactlyOnceInOrder() {
    List<String> seen = new ArrayList<>();
    String cursor = null;
    int pages = 0;
    do {
      MissionPage page = Pager.page(five(), 1, cursor);
      seen.addAll(ids(page));
      cursor = page.nextPageCursor();
      pages++;
    } while (cursor != null);
    assertThat(pages).isEqualTo(5);
    assertThat(seen).containsExactly(Fixtures.ulid(5), Fixtures.ulid(4), Fixtures.ulid(3), Fixtures.ulid(2), Fixtures.ulid(1));
  }

  @Test
  void aNextCursorIsTheLastIdAndIsOnlyOfferedWhenMoreItemsRemain() {
    List<MissionOverview> listing = Fixtures.overviews("", "", "");
    MissionPage first = Pager.page(listing, 2, null);
    assertThat(ids(first)).containsExactly(Fixtures.ulid(3), Fixtures.ulid(2));
    assertThat(first.nextPageCursor()).isEqualTo(PageCursor.encode(Fixtures.ulid(2))).startsWith("v2.");
    MissionPage last = Pager.page(listing, 2, first.nextPageCursor());
    assertThat(ids(last)).containsExactly(Fixtures.ulid(1));
    assertThat(last.nextPageCursor()).isNull();
    assertThat(Pager.page(listing, 3, null).nextPageCursor()).isNull();
  }

  /** A walk resumes after the cursor's id even when that Mission is gone by the next page. */
  @Test
  void aCursorOfAMissionThatIsGoneResumesAfterItsId() {
    List<MissionOverview> listing = new ArrayList<>(five());
    String cursor = Pager.page(listing, 2, null).nextPageCursor();
    listing.removeIf(o -> o.missionId().value().equals(Fixtures.ulid(4)));
    assertThat(ids(Pager.page(listing, 2, cursor))).containsExactly(Fixtures.ulid(3), Fixtures.ulid(2));
  }

  @Test
  void anEmptyListingIsAnEmptyPage() {
    MissionPage page = Pager.page(List.of(), null, null);
    assertThat(page.items()).isEmpty();
    assertThat(page.nextPageCursor()).isNull();
    assertThat(page.missionCount()).isZero();
    assertThat(page.pageSize()).isEqualTo(50);
  }

  @Test
  void aCursorThatIsNoMissionIdOrOfTheFormerVersionIsRefused() {
    String notAnId = "v2." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("kitty-specs/x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    assertThatThrownBy(() -> Pager.page(five(), 50, notAnId)).isInstanceOfSatisfying(InvalidPageCursor.class, e -> assertThat(e.reason()).isEqualTo(InvalidPageCursor.Reason.UNLISTED));
    String v1 = "v1." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(("2026-09-01T10:00:00Z\n" + Fixtures.ulid(2) + "\nkitty-specs/x").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    assertThatThrownBy(() -> Pager.page(five(), 50, v1)).isInstanceOfSatisfying(InvalidPageCursor.class, e -> assertThat(e.reason()).isEqualTo(InvalidPageCursor.Reason.WRONG_VERSION));
  }

  @Test
  void anEmptyCursorIsRefusedWhileAbsentMeansFirstPage() {
    assertThatThrownBy(() -> Pager.page(five(), 50, "")).isInstanceOf(InvalidPageCursor.class);
    assertThat(Pager.page(five(), 50, null).items()).hasSize(5);
  }

  @Test
  void pageSizeIsBoundedByTheContract() {
    assertThat(PageSize.resolve(null)).isEqualTo(50);
    assertThat(PageSize.resolve(201)).isEqualTo(200);
    assertThat(PageSize.resolve(0)).isEqualTo(1);
  }
}
