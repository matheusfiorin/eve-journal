# Industrial classification: policy v1

Status: criteria specified for the future adapter; implementation and broader game-client reconciliation are separate work.
The [family registry](industrial-classification-policy.json) is an application decision backed by the pinned source
groups, not a native CCP `shipClass` field. It records its policy version, reviewed release/table/body hash and twenty
reviewed inventory groups. Its `sourceName` labels support human review; they are not runtime string-matching rules.

## Scope and evidence

Discover candidates from published types and actual manufacturing recipes. There is no ship-type allowlist, name
pattern or BPO-price ceiling. The registry limits the families that can be positively classified in the first MVP;
unregistered groups remain visible as unknown. Native category 6 is ships and category 9 is blueprints in the pinned
evidence. Inventory `groupID` and ship-tree `groupID` are separate namespaces.

The initial reviewed subcapital groups are Frigate 25, Cruiser 26, Battleship 27, Hauler 28, Shuttle 31, Combat
Battlecruiser 419, Destroyer 420, Mining Barge 463, Industrial Command Ship 941 and Attack Battlecruiser 1201.
Reviewed capitals are Titan 30, Dreadnought 485, Freighter 513, Carrier 547, Supercarrier 659, Capital Industrial Ship
883, Jump Freighter 902, Force Auxiliary 1538, Lancer Dreadnought 4594 and Command Carrier 5120.

These assignments are reviewed policy, not a claim that one sampled ship proves every member's metadata. T2/T3,
faction and special variants remain excluded from the initial calculations. Capital recipes remain unsupported.
Adding a family requires a source-backed policy revision; a new ship in an existing reviewed family is still evaluated
from its own publication, technology, variant and recipe evidence.

## Decision order

| Check | Requirement | Failure or missing evidence |
|---|---|---|
| Source integrity | One release, validated native schema, unambiguous IDs and complete required source objects | Reject the new generation on structural/release failure; retain the older generation with its actual age |
| Publication and kind | Explicit ship/blueprint publication and valid inventory category/group relationships | Explicit unpublished/non-ship/non-manufacturing exclusions; unknowns cannot become ready |
| Technology | Explicit valid `types.techLevel`; dogma 422, when explicitly present, must agree | Missing/invalid/conflicting tech stays unknown; do not apply attribute default 1 |
| Metagroup | Use explicit native metagroup and/or explicit dogma 1692; if both exist, require agreement and a known definition | Invalid, conflicting or new metagroup needs review; no inferred metagroup 1 |
| Market ancestry | Resolve every parent to ship market root 4, detect cycles and preserve the IDs used | Missing parent, cycle or wrong root prevents a complete variant decision |
| Variant | Apply the precedence below after validating the evidence | No positive standard rule means unknown, never standard by subtraction |
| Ship class | Use the reviewed inventory-group registry with the consistency checks below | Unknown group or inconsistent included members yields unknown group classification |
| Recipe readiness | Known quantities, manufacturing time, materials, skill requirements and references | Preserve incomplete rows/issues; source/schema validity alone is insufficient |

The final adapter must also preserve diagnostics that explain exclusions and uncertainty. A fixed reason order is
needed for reproducible output; reordered arrays must not select an arbitrary winner from duplicate evidence.

## Technology and variant are independent

Use this variant precedence after the source/metadata/ancestry checks:

1. An ancestry containing market group 1612 establishes `special`. Retain any faction/technology evidence too.
2. Otherwise, effective metagroup 4 establishes `faction`; a faction-related market path corroborates it.
3. Otherwise, explicit T1 with effective metagroup 1 and a complete, reviewed ordinary-family market path may
   establish `standard`. An unreviewed or faction/special path cannot be treated as ordinary just because another
   marker is absent. The adapter must review additional paths before enabling them.
4. Otherwise retain an unknown variant. Non-T1 is independently excluded from this MVP; a guessed variant is not
   required to explain that exclusion.

Special/faction overlap is not inherently contradictory: the internal single-value variant uses the more restrictive
`special` label while retaining both source markers. Likewise, Marshal being T2 and special is valid. Real conflicts
are incompatible explicit values for the same semantic field, such as native and dogma technology disagreeing.

`factionID` identifies affiliation and never suffices to identify a faction variant. Rifter demonstrates that case.
Praxis demonstrates that T1 with no metagroup can still be positively special through its ancestry. Orca, Bowhead
and Impairor do not become standard from missing metagroup information; absent native and dogma markers remain absent.

## Group-level class and conflicts

Require a valid type-dogma record before declaring the consistency check complete. An absent override of 1785 is not
a failed record, an explicit zero or proof of subcapital status. Its definition default 0 is not used to rescue missing
data. A reviewed positive family assignment supplies class evidence; an unregistered group does not receive a class
from the absence of capital indicators.

- Numeric override 1785 must be 0 or 1; invalid or duplicate overrides require an issue rather than a first/last winner.
- Explicit 1 or market ancestor 1381 conflicts with a reviewed subcapital family. Explicit 0 conflicts with a reviewed
  capital family. Investigate the conflict; do not silently prefer the registry, dogma or market path.
- A valid capital/faction/special marker on an unregistered family is retained as evidence, but does not automatically
  approve the group or enable its recipes. Missing ancestry remains unknown, not negative evidence against capital status.
- The current normalized contract stores `shipClass` on the group. If included members conflict, keep the affected
  group's normalized class unknown and record the conflicting type IDs in adapter diagnostics. Do not arbitrarily
  assign one member's class to the whole group or drop the inconvenient row. A finer per-type contract would require
  a separate versioned design change.

Capitals remain disabled even when fully classified. Incomplete evidence has priority over a claim of recipe readiness.
The registry and source tests establish reviewable inputs; they do not ship a classifier or enable Build calculations.
