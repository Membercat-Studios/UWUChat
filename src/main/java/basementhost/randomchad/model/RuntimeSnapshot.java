package basementhost.randomchad.model;

import basementhost.randomchad.lang.LanguageManager.LanguageBundle;

public record RuntimeSnapshot(UwuSettings settings, LanguageBundle language, long revision, String localDraft) {
}
