package com.fairwayoracle.client;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Maps any known tournament name variant (from SlashGolf API or the TSV)
 * to the app's internal slug (e.g. "masters", "usopen", "genesis").
 *
 * Both Phase 1 (SlashGolf backfill) and Phase 2 (TSV ingestion) use this mapper
 * so that tournament_results.tourn_id is always the app slug.
 */
@Component
public class TournamentNameMapper {

    /** Flat map: lowercase normalised name → app slug */
    private static final Map<String, String> EXACT = new HashMap<>();

    /** Ordered list of (substring, appId) for fallback matching */
    private static final String[][] PATTERNS = {
        // Order matters: more specific patterns first

        // ---- Majors ----
        {"masters tournament",           "masters"},
        {"masters",                       "masters"},
        {"pga championship",              "pga"},
        {"u.s. open",                     "usopen"},
        {"us open",                       "usopen"},
        {"the open championship",         "open"},
        {"the open",                      "open"},
        {"open championship",             "open"},

        // ---- Signature / Flagship ----
        {"the players championship",      "players"},
        {"players championship",          "players"},

        // ---- FedEx Playoffs ----
        {"fedex st. jude championship",   "stjude"},
        {"fedex st. jude classic",        "stjude"},
        {"wgc-fedex st. jude",            "stjude"},
        {"northern trust",                "stjude"},  // THE NORTHERN TRUST = 1st playoff, became St Jude
        {"the barclays",                  "stjude"},
        {"dell technologies championship","bmw"},  // was 2nd playoff, became BMW slot
        {"deutsche bank championship",    "bmw"},
        {"bmw championship",              "bmw"},
        {"tour championship",             "tour"},   // catches "TOUR Championship" & "Tour Championship"
        {"tour championship by coca-cola","tour"},

        // ---- WGC (map to nearest app equivalent) ----
        {"wgc-bridgestone",               "bmw"},
        {"world golf championships-bridgestone","bmw"},
        {"wgc-cadillac",                  "miami"},
        {"world golf championships-cadillac","miami"},
        {"wgc-mexico championship",       "miami"},  // WGC-Mexico → Cadillac slot
        {"world golf championships-mexico","miami"},
        {"wgc-workday championship",      "valspar"}, // one-off 2021 replacement
        {"wgc-hsbc champions",            null},  // played in Asia, skip
        {"world golf championships-hsbc", null},

        // ---- Regular events (current + historical names) ----
        {"sony open",                     "sony"},
        {"the american express",          "amex"},
        {"american express",              "amex"},
        {"careerbuilder challenge",       "amex"},
        {"desert classic",                "amex"},
        {"humana challenge",              "amex"},
        {"farmers insurance open",        "farmers"},
        {"farmers insurance",             "farmers"},
        {"wm phoenix open",               "phoenix"},
        {"waste management phoenix open", "phoenix"},
        {"phoenix open",                  "phoenix"},
        {"at&t pebble beach",             "pebble"},
        {"pebble beach",                  "pebble"},
        {"the genesis invitational",      "genesis"},
        {"genesis invitational",          "genesis"},
        {"genesis open",                  "genesis"},
        {"northern trust open",           "genesis"}, // at Riviera pre-2017
        {"cognizant classic",             "cognizant"},
        {"honda classic",                 "cognizant"},
        {"arnold palmer invitational",    "api"},
        {"puerto rico open",              "puertorico"},
        {"valspar championship",          "valspar"},
        {"crowne plaza invitational",     "colonial"},
        {"dean & deluca invitational",    "colonial"},
        {"fort worth invitational",       "colonial"},
        {"charles schwab challenge",      "colonial"},
        {"shell houston open",            "houston"},
        {"houston open",                  "houston"},
        {"cadence bank houston open",     "houston"},
        {"vivint houston open",           "houston"},
        {"texas children",                "houston"},
        {"valero texas open",             "valero"},
        {"rbc heritage",                  "heritage"},
        {"zurich classic",                "zurich"},
        {"cadillac championship",         "miami"},
        {"truist championship",           "truist"},
        {"wells fargo championship",      "truist"},
        {"at&t byron nelson",             "byron"},
        {"cj cup byron nelson",           "byron"},
        {"the memorial tournament",       "memorial"},
        {"memorial tournament",           "memorial"},
        {"rbc canadian open",             "canadian"},
        {"canadian open",                 "canadian"},
        {"travelers championship",        "travelers"},
        {"john deere classic",            "deere"},
        {"genesis scottish open",         "scottish"},
        {"scottish open",                 "scottish"},
        {"3m open",                       "3m"},
        {"rocket mortgage classic",       "rocket"},
        {"rocket classic",                "rocket"},
        {"wyndham championship",          "wyndham"},

        // ---- Tournaments NOT in the app (explicitly null to skip) ----
        {"fortinet championship",         null},
        {"safeway open",                  null},
        {"frys.com open",                 null},
        {"sanderson farms",               null},
        {"shriners",                      null},
        {"bermuda championship",          null},
        {"butterfield bermuda",           null},
        {"corales puntacana",             null},
        {"mexico open",                   null},
        {"barbasol championship",         null},
        {"bank of utah",                  null},
        {"myrtle beach classic",          null},
        {"isco championship",             null},
        {"mayakoba",                      null},
        {"ohl classic",                   null},
        {"world wide technology",         null},
        {"cimb classic",                  null},
        {"cj cup",                        null},  // Asia editions
        {"sbs tournament",                null},
        {"hyundai tournament of champions",null},
        {"sentry tournament of champions",null},
        {"the sentry",                    null},
        {"hero world challenge",          null},
        {"black desert championship",     null},
        {"procore championship",          null},
        {"quicken loans national",        null},
        {"a military tribute",            null},
        {"greenbrier classic",            null},
        {"palmetto championship",         null},
        {"workday charity open",          null},
        {"zozo championship",             null},
        {"rsm classic",                   null},
        {"mcgladrey classic",             null},
        {"q-school",                      null},
        {"baycurrent",                    null},
    };

    static {
        for (String[] entry : PATTERNS) {
            EXACT.put(entry[0].toLowerCase(), entry[1]); // preload into exact map too
        }
    }

    /**
     * Returns the app slug for the given tournament name, or empty if unmapped/skipped.
     * A returned empty Optional means "skip this tournament" (either unmapped or explicitly null).
     */
    public Optional<String> toAppId(String rawName) {
        if (rawName == null || rawName.isBlank()) return Optional.empty();
        String norm = normalise(rawName);

        // 1. Exact match on normalized name
        if (EXACT.containsKey(norm)) {
            return Optional.ofNullable(EXACT.get(norm));
        }

        // 2. Substring match against pattern list (most specific patterns listed first)
        for (String[] entry : PATTERNS) {
            if (norm.contains(entry[0].toLowerCase())) {
                return Optional.ofNullable(entry[1]);
            }
        }

        // 3. Unknown — return empty (caller decides to skip or log)
        return Optional.empty();
    }

    private String normalise(String name) {
        return name.toLowerCase()
                   .replace("pres.", "presented by")
                   .replace("pres. by", "presented by")
                   .replace("presented by mastercard", "")
                   .replace("presented by workday", "")
                   .replace("presented by nationwide", "")
                   .replaceAll("[^a-z0-9\\s.&-]", "")
                   .replaceAll("\\s+", " ")
                   .strip();
    }
}
