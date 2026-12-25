package org.speckitty.missionstatus.domain.readmodel.reducer;

import org.speckitty.missionstatus.domain.model.Actor;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;
import org.speckitty.missionstatus.domain.model.TransitionDetail;

/** Test builders for referenced lane rows. The state names are open: the fold reads them as written. */
final class Events {

  static final DefinitionRef DEFINITION = new DefinitionRef("research-inquiry", "charter:research-inquiry", "1");

  private Events() {}

  /** A row moving {@code wp} from {@code from} (null: no state held) to {@code to}; its canonical key is its id, at and move. */
  static ReferencedEvent move(String id, String at, String wp, String from, String to) {
    return row(id, at, wp, from, to, false, DEFINITION, id + "|" + at + "|" + from + "|" + to);
  }

  static ReferencedEvent forced(String id, String at, String wp, String from, String to) {
    return row(id, at, wp, from, to, true, DEFINITION, id + "|" + at + "|" + from + "|" + to + "|forced");
  }

  static ReferencedEvent row(String id, String at, String wp, String from, String to, boolean force, DefinitionRef definition, String canonicalKey) {
    return new ReferencedEvent(id, at, wp, from, to, definition, force, null, Actor.ofText("x"), new TransitionDetail(null, null, canonicalKey));
  }
}
