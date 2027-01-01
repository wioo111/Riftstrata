"""Reviewed R119 English fallback-only inverse for historical source guards."""
from hashlib import sha256
MERCHANT_OLD_SHA='aa61db9d5f0200a5f856b3c6e8512412db385dbcae5bdf8e3d80a27cb1a3c88a'
MERCHANT_NEW_SHA='cc9e94e910a23ae979908a7e1db26ca2d2a39272c79f73c17666ad438b9dbe5f'
def before_merchant_copy(s):
    for new,old in [('case "survey_only" -> Component.translatableWithFallback(MENU_STATUS+state,"%1$s · %2$s",args);', 'case "survey_only" -> Component.translatableWithFallback(MENU_STATUS+state,"%1$s survey chart. Entrance unverified · %2$s.",args);'), ('case "reopen_required" -> Component.translatableWithFallback(MENU_STATUS+state,"%s: close trades and speak again.",args);', 'case "reopen_required" -> Component.translatableWithFallback(MENU_STATUS+state,"Old %s chart invalid. Close and reopen to review any new chart.",args);'), ('case "origin_moved" -> Component.translatableWithFallback(MENU_STATUS+state,"Close trades and speak again.",args);', 'case "origin_moved" -> Component.translatableWithFallback(MENU_STATUS+state,"The cartographer moved. Reopen trades to check again.",args);'), ('case "reopen_closed" -> Component.translatableWithFallback(MENU_STATUS+state,"%s: speak again.",args);', 'case "reopen_closed" -> Component.translatableWithFallback(MENU_STATUS+state,"Old %s chart needs checking. Reopen trades to review any new chart.",args);'), ('case "refreshed" -> Component.translatableWithFallback(MENU_STATUS+state,"%s chart updated.",args);', 'case "refreshed" -> Component.translatableWithFallback(MENU_STATUS+state,"Updated %s chart. Check its marker again.",args);'), ('case "continue_local" -> Component.translatableWithFallback(MENU_STATUS+state,"Ask in another village.",args);', 'case "continue_local" -> Component.translatableWithFallback(MENU_STATUS+state,"No trail? Ask in another village.",args);'), ('case "shown_rank" -> Component.translatableWithFallback(MENU_STATUS+state,"%1$s: ask a %2$s cartographer or sneak-use your clue in open air.",args);', 'case "shown_rank" -> Component.translatableWithFallback(MENU_STATUS+state,"No %1$s here. Ask at %2$s rank or sneak-use your clue in open air.",args);'), ('case "shown_unlisted" -> Component.translatableWithFallback(MENU_STATUS+state,"%1$s · %2$s",args);', 'case "shown_unlisted" -> Component.translatableWithFallback(MENU_STATUS+state,"No %1$s for sale. %2$s",args);')]:
        assert s.count(new)==1 and old not in s, new
        s=s.replace(new,old,1)
    return s

WAYFINDING_OLD_SHA='97bb84db748bd4a2647846fe25066b31acc3d7ccdb7436d473165ae429e89a75'
WAYFINDING_NEW_SHA='92be6e12c4d64b2cee0d2a86afa761c94f74dd60d76df632e24e4f7226a4b8a1'
def before_wayfinding_copy(s):
    for new,old in [('Component.translatableWithFallback(\n                    "riftstrata.wayfinding.field.gate_uncertain","Return to dry ground.")', 'Component.translatableWithFallback(\n                    "riftstrata.wayfinding.field.gate_uncertain","Crossing unverified. Stay on dry ground and recheck.")')]:
        assert s.count(new)==1 and old not in s, new
        s=s.replace(new,old,1)
    return s
