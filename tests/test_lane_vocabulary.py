"""The package carries no closed lane vocabulary since 13.0.0.

A status row's states are open names of the lifecycle definition it was made under
(#377, #396). #396 removed ``Lane`` from the diary and the payload, #382 removed its
recordable uses, and #380 removed the enum itself with its last user, the 12.x
status-transition parity corpus (``contracts/lane-vocabulary.md``).
"""

from __future__ import annotations

import spec_kitty_events
import spec_kitty_events.diary as diary
import spec_kitty_events.status as status


def test_the_package_declares_no_lane_vocabulary() -> None:
    """No module a consumer imports offers a closed ``Lane`` vocabulary to judge names by."""
    for module in (spec_kitty_events, status, diary):
        assert not hasattr(module, "Lane"), module.__name__
    assert "Lane" not in spec_kitty_events.__all__
    assert not hasattr(diary, "NON_DISPLAY_LANES")
