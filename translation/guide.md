# Lishogi translation style guide

## Shogi terminology

**Established local shogi usage comes first.** This includes English loanwords and spellings that differ from the language’s usual transcription of Japanese. Local shogi associations’ rules, teaching materials and tournament commentary are good examples of community usage. The target language’s Wikipedia article on shogi is a useful reference for the game’s name and terminology. If it differs from established local shogi usage, follow the community.

**Keep shogi and chess distinct.** Never translate *shogi* as *chess* or *Japanese chess*. Mention chess only where the source refers to it or compares the two games. Shared names for pieces and concepts are appropriate when local shogi players use them with the same meaning.

**When there is no good local equivalent, use the Japanese shogi term.** Base the spelling on the Japanese reading and the target language’s own transcription conventions, including script, consonants, long vowels, diacritics and spacing. English romanization can obscure these distinctions. For Latin-script languages without an established convention, use Hepburn romanization.

| Japanese | English | Czech | Usage |
| --- | --- | --- | --- |
| 将棋 (しょうぎ) | shogi | šógi | Czech *š* represents the initial sound and *ó* marks the long vowel. |
| 持将棋 (じしょうぎ) | Impasse | Džišógi | The Czech fallback is *Džišógi* as a label and *džišógi* in running text. Never use *Slepá cesta* for this concept. |

Use the same term for the same concept across menus, lessons, results and help text, with natural inflection and capitalization. Preserve distinctions between related concepts. A *draw* is a result, while *impasse* is a specific reason a game can end.

Explain a term only when the player-facing source text does, even in beginner lessons. A definition in a source `comment` provides context for the translator.

## Names for the two sides

Lishogi offers three naming options. The two translated pairs must remain distinct, even where local players favour one system.

| Setting | Wording |
| --- | --- |
| Black / White | `black` and `white` use the local colour names for the two sides. |
| Sente / Gote | `sente` and `gote` use the local forms of the Japanese terms. In Japanese these are 先手 and 後手. |
| 先手 / 後手 | These labels are hardcoded in every locale. In Japanese the last two settings intentionally look identical. |

The [introductory lesson](source/learn.xml) (`senteGoesFirst`) uses both translated pairs together to teach the relationship between them.

In handicap games, *shitate* receives the handicap and *uwate* gives it. Whenever the source uses *sente/gote* or *shitate/uwate*, preserve the corresponding pair in the local spelling. Never substitute colour names for either pair.

| English | Japanese | Czech |
| --- | --- | --- |
| Sente | 先手 | Sente |
| Gote | 後手 | Gote |
| Shitate | 下手 | Šitate |
| Uwate | 上手 | Uwate |

## Tone and form of address

Write for a player you have just met. Be friendly, concise and respectful. Prefer neutral wording when it sounds natural and makes the action clear. When addressing the player directly, use the polite form customary in that language for a public website. Where both formal and familiar address are natural, choose formal. Keep the register consistent across the site.

In Czech, use *vykání* for direct address. A button can say **Vybrat barvu**. An instruction can say **Vyberte si barvu.** Avoid *tykání* such as **Vyber si barvu.**

For languages without specific guidance, follow the same level of courtesy using local conventions for pronouns, verb forms and politeness. Comparable local interfaces are a useful reference. In English, a direct instruction like **Choose a colour** already fits this tone.

## Interface language

- **English variants.** The source uses British English (en-GB). Use American English in en-US, for example *color* for *colour* and *canceled* for *cancelled*. Keep wording that works in both variants.
- **Typography.** Follow local conventions for quotation marks, apostrophes, spacing, punctuation and capitalization. Keep literal input intact.
- **Space.** Keep board controls, chart labels and mobile buttons short. Respect length limits in source comments and check the available space with realistic values.
- **Warnings.** Account warnings and moderation messages should reflect the seriousness of the situation.
- **Labels.** A button names an action. A game result states an outcome. Preserve conditions, negation, numbers and consequences.
- **Names.** Translate ordinary interface language and descriptive feature names naturally. Use the same feature name on the button, destination page and help screen. Keep *Lishogi*, usernames and technical identifiers intact.
- **Literal input.** Preserve commands, URLs, file format names and typed examples exactly, including `/help`, `KIF`, `CSA`, `SFEN` and the screen reader command `p N`.
- **Fragments.** Grammar and punctuation depend on the complete sentence. For example, the application adds a period after the `closeYourAccount` link in [contact.xml](source/contact.xml), so the link text ends without one.

## Placeholders and plurals

A placeholder can stand for a name, link, number or another translated phrase. The source `comment` describes its role. Phrase sentences so that usernames can remain unchanged and the wording makes no assumptions about a player’s gender.

- Test side names with each naming setting and with *shitate* and *uwate* in handicap games. Choose wording that works with the inserted label as supplied, without inflecting it or assuming its grammatical gender.
- Preserve every placeholder and its number of occurrences. Numbered placeholders such as `%1$s`, `%2$s` and `%3$s` can move with their meaning. In [site.xml](source/site.xml) (`xPlayedY`), `%1$s` still refers to the first player even if mentioned second. Unnumbered `%s` placeholders take arguments in order. Keep the two styles separate.
- Copy percent signs as written. Plain text such as `3%` uses a single percent sign. The server formatter uses `%%` for a literal percent sign when formatting arguments.
- Plural forms follow the target locale’s whole-number rules on the [server](../modules/i18n/src/main/I18nQuantity.scala) and [client](../ui/@build/i18n/src/quantity.ts). For Czech `nbMoves`, `one` covers 1, `few` covers 2–4 and `other` covers 0 and 5 or more. Japanese uses `other` alone.
- Each form must work for every count it covers. English `xGamesFound` in [search.xml](source/search.xml) uses “One game found” and “%s games found”. When `one` also covers 0 (French) or 21 (Russian), keep `%s` in that form so the actual count is displayed.
- For fractional durations (`nbSeconds` and `nbMinutes`), the client uses `Intl.PluralRules`. Check values such as 0.25, 1.5 and 3.5. Czech uses `many` for these fractions, as in *1,5 minuty* and *3,5 sekundy*.
- Use a separate string for a label without a count. In [team.xml](source/team.xml), `teamLeadersHeading` names the management page. The list label `teamLeaders` uses the number of names to select its form even though the number itself is hidden.
