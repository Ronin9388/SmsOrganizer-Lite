# SmsOrganizer Lite --- Rules Engine and Intelligent Classification Architecture

## Objective

Redesign the existing SMS rules system into a group-based, reusable,
AI-assisted classification architecture.

The redesign must eliminate the current one-rule-per-phone-number
approach and introduce three classification modes: **AI, Balanced, and
Manual**.

The system has four main responsibilities:

1.  Manage reusable rules for known senders and message content.
2.  Decide whether deterministic rules, AI, or the user should classify
    each incoming message.
3.  Discover unknown senders and unfamiliar message patterns.
4.  Learn from user-approved decisions and corrections without silently
    changing permanent rules.

The architecture should preserve the existing SMS database, categories,
People system, offline-first operation, Kotlin, Jetpack Compose, and
Material 3 foundation.

------------------------------------------------------------------------

## 1. Overall architecture

``` text
INCOMING SMS
    |
    v
IDENTITY & CONTENT ANALYZER
    |-- Normalize sender number / sender ID
    |-- Identify saved contacts
    |-- Extract message patterns
    |-- Detect duplicates
    |
    v
CLASSIFICATION CONTROLLER
    |-- AI mode
    |-- Balanced mode
    |-- Manual mode
    |
    v
RULE & KNOWLEDGE ENGINE
    |-- Number Groups
    |-- Content Rules and Groups
    |-- Combined Rules
    |-- Approved user decisions
    |-- Learning memory
    |
    v
DECISION RESOLVER
    |-- Block
    |-- Move to Junk
    |-- Move to category
    |-- Trust / allow
    |-- Label
    |-- Send to review
    |
    v
FEEDBACK & LEARNING LOOP
    |-- User approvals
    |-- User corrections
    |-- Rule suggestions
    |-- Approved pattern updates
```

The `ClassificationController` is the central coordinator. It determines
which source is permitted to make a classification decision at any given
time.

Keep the RuleEngine, ClassificationController, DiscoveryEngine,
LearningEngine, and DecisionResolver as separate components.

------------------------------------------------------------------------

## 2. Classification modes

Create a setting called **Classification Control**. It determines who is
responsible for sorting incoming messages and discovering new senders or
content patterns.

### AI Mode

-   Existing explicit user decisions and approved rules remain
    authoritative.
-   AI classifies unmatched or ambiguous messages.
-   High-confidence classifications may be applied automatically
    according to configured safety policies.
-   Low-confidence results are sent to New & Unrecognized.
-   AI may suggest reusable rules or group updates.
-   AI must not create or activate permanent blocking rules without
    explicit user approval.

AI mode does not mean ignoring the rule database. It means AI is allowed
to make decisions when existing approved rules do not already resolve
the case.

### Balanced Mode --- Recommended default

-   Deterministic rules handle known cases.
-   AI handles unmatched or ambiguous cases.
-   High-confidence AI classifications may be applied automatically
    according to the configured threshold.
-   Uncertain or conflicting results are sent to New & Unrecognized.
-   AI can suggest new rules, but permanent rules require user approval.

### Manual Mode

-   Existing user-approved rules continue to classify automatically.
-   Unmatched senders and unfamiliar content patterns enter New &
    Unrecognized.
-   AI may optionally provide suggestions, but must not automatically
    assign a category or create a rule.
-   The user decides how unknown senders and content should be handled.

Changing modes must not delete or rewrite existing rules, groups, or
learning history.

### Suggested initial confidence policy

These are starting values, not calibrated probabilities. Validate and
calibrate them against real classification outcomes.

  -----------------------------------------------------------------------
  Confidence                          Suggested behavior
  ----------------------------------- -----------------------------------
  90--100%                            Automatic classification may be
                                      allowed in AI and Balanced modes

  70--89%                             Automatic classification only if
                                      explicitly enabled by policy;
                                      otherwise review

  Below 70%                           Send to New & Unrecognized
  -----------------------------------------------------------------------

Confidence alone must never authorize blocking. Blocking requires an
explicit user-approved sender rule.

------------------------------------------------------------------------

## 3. Number Groups

Replace individual sender rules with reusable **NumberGroups**.

Required built-in groups:

1.  **Blocked Senders** --- senders explicitly blocked by the user.
2.  **Promotional Senders** --- senders whose messages should be routed
    to Junk.
3.  **Trusted Senders** --- senders protected from automatic junk
    classification.
4.  **Custom Sender Groups** --- user-created groups such as Banks,
    Delivery Services, Government, Work, Family, and other categories.

Each group should contain multiple number or sender-ID entries. A group
is one reusable collection, not one rule per number.

Each group should support:

-   Name and optional description.
-   Action or behavior.
-   Optional destination category.
-   Enabled/disabled state.
-   Creation and modification timestamps.
-   Searchable, expandable number list.
-   Bulk add, remove, move, merge, and reassign operations.

Support phone numbers, short codes, and alphanumeric sender IDs.

Normalize phone numbers consistently, preferably using international
numbering rules where possible. Do not incorrectly merge distinct sender
identities.

Prevent accidental duplicate entries within a group. If the same sender
appears in groups with conflicting behaviors, detect the conflict and
ask the user to resolve it.

Custom groups should support configurable behavior:

-   Move to a category.
-   Mark as trusted.
-   Move to Junk.
-   Block.
-   Apply a label.
-   No automatic action; use the group only as a condition in combined
    rules.

Number lists must be collapsible and lazy-loaded. Never render thousands
of entries at once.

------------------------------------------------------------------------

## 4. Content Rules and Content Groups

Content rules must be independent of phone numbers.

A content rule should support:

-   Keywords.
-   Exact phrases.
-   Excluded keywords or phrases.
-   Regular expressions.
-   ANY / ALL matching.
-   Optional case sensitivity.
-   Optional word-boundary matching.
-   Configurable action.
-   Optional destination category.
-   Enabled/disabled state.

Content groups should collect related rules, for example:

**Financial Messages** - Banking Transactions - Card Notifications -
Payment Confirmations - Account Statements - Loan Notifications

**Advertising** - Special Offers - Discounts - Promotions - Subscription
Advertising

**Verification** - One-time passwords - Verification codes - Login codes

A content rule can be reused across multiple sender groups. For example,
a Verification Codes rule can recognize messages from banks, websites,
delivery companies, and other services without creating a separate rule
for every sender.

Content-only classification must work even when the sender is unknown.

------------------------------------------------------------------------

## 5. Combined Rules

Introduce **CombinedRules** that reference existing NumberGroups and
ContentGroups. They must not copy or duplicate their underlying numbers
or keywords.

Support:

-   Sender group AND content group.
-   Sender group OR content group.
-   Sender group AND NOT content group.
-   Multiple sender groups.
-   Multiple content groups.
-   Configurable priority.
-   Configurable action and destination category.

Examples:

  Sender group          Content group        Result
  --------------------- -------------------- ----------------
  Banks                 Financial Messages   Finance
  Banks                 Verification Codes   OTPs
  Promotional Senders   Advertising          Junk
  Delivery Services     Delivery Updates     Delivery
  Unknown Senders       Verification Codes   OTPs or review

The last example requires a configurable policy. A verification code
from an unknown sender must not automatically make that sender trusted.

A message must still be classifiable by sender alone when content is
unfamiliar, or by content alone when sender is unknown.

------------------------------------------------------------------------

## 6. New & Unrecognized discovery system

Create a dedicated **New & Unrecognized** discovery and review center.

It is a temporary review queue, not a permanent category or ordinary
sender group.

It must detect three situations:

-   `NEW_SENDER` --- a sender not found in existing sender groups or
    approved sender records.
-   `NEW_CONTENT` --- a known sender sends an unfamiliar content
    pattern.
-   `NEW_SENDER_AND_CONTENT` --- both sender and content are unfamiliar.

### Sender discovery

When a new sender appears:

-   Create one sender observation record.
-   Do not create another record for every subsequent message from that
    sender.
-   Accumulate message count.
-   Record first-seen and last-seen timestamps.
-   Keep representative message examples, subject to privacy and
    retention settings.
-   Record AI-proposed classification.
-   Record user-assigned classification.
-   Track review status.
-   Associate observed content patterns.

### Content discovery

A known sender can send unfamiliar content.

Example:

-   A bank is already in the Finance sender group.
-   It sends a card-delivery notification that does not match existing
    content rules.
-   The system recognizes the sender but records the new content pattern
    independently.
-   The user can add the pattern to an existing Finance content group
    without creating another sender rule.

### Combined discovery

If neither sender nor content is recognized, preserve the observation
and their relationship.

The same content can be sent by many different senders, and one sender
can send many different message types. The data model must preserve
these independent identities and their associations.

### User actions

Allow the user to:

-   Add a sender to an existing group.
-   Create a new sender group.
-   Create or update a content rule.
-   Add content to an existing content group.
-   Create a combined rule.
-   Assign a category.
-   Move to Junk.
-   Block a sender.
-   Trust a sender.
-   Ignore or dismiss a pattern.

After the user makes a decision, resolve the observation and update the
corresponding reusable group or rule. Keep an audit record of the
decision.

------------------------------------------------------------------------

## 7. ClassificationController

Implement a centralized `ClassificationController` that chooses the
permitted classification source.

Inputs:

-   Current operating mode.
-   Existing approved rules.
-   Sender history.
-   Content history.
-   User-approved corrections.
-   AI confidence.
-   Rule conflicts.
-   Unknown sender/content status.
-   User safety settings.

Outputs:

-   Final action.
-   Final category.
-   Decision source.
-   Confidence, if available.
-   Explanation.
-   Whether user review is required.
-   Whether a new rule should be suggested.

### Suggested evaluation sequence

1.  Check explicit user decisions and manual overrides.
2.  Check explicit block and trusted-sender policies.
3.  Evaluate existing approved number rules.
4.  Evaluate content rules.
5.  Evaluate combined rules.
6.  Detect conflicts.
7.  If no approved rule resolves the message, consult the
    ClassificationController mode.
8.  In AI or Balanced mode, request AI classification when permitted.
9.  Apply the confidence and safety policy.
10. If unresolved, record the observation in New & Unrecognized.
11. Store the decision source and relevant explanation in classification
    history.

The exact precedence between trusted and blocked senders must be
explicit. A deliberate block must not silently disappear because a
sender is also in a trusted group. Detect contradictory assignments and
require a clear resolution.

Do not let AI override explicit user decisions.

------------------------------------------------------------------------

## 8. Learning Engine

Implement a separate `LearningEngine`.

Record:

-   Accepted classifications.
-   User corrections.
-   Explicitly approved rules.
-   Sender/content associations.
-   Repeated message patterns.
-   Rule suggestions.
-   Rejected suggestions, where useful.

### Learning sequence

1.  A new message arrives.
2.  AI analyzes sender and content when the active mode permits it.
3.  The user approves or corrects the proposed classification, or the
    system applies an allowed automatic decision.
4.  Store the classification outcome and its source.
5.  Suggest a reusable rule or group update when appropriate.
6.  Require user approval before promoting a suggestion to a permanent
    rule, unless the user has explicitly configured a safe auto-rule
    policy.
7.  Apply the approved rule to future messages.

Do not convert one classification into a permanent rule automatically.

Do not assume that all messages from one sender belong to the same
category. A sender may send OTPs, marketing messages, and transaction
notifications.

Learn from sender and content patterns independently, and preserve their
relationships.

The learning system should be local-first. Do not upload SMS content to
external services without explicit user consent.

------------------------------------------------------------------------

## 9. Decision Resolver and safety

Create a separate `DecisionResolver` to turn rule or AI results into
final actions.

Supported actions:

-   `BLOCK`
-   `JUNK`
-   `MOVE_TO_CATEGORY`
-   `TRUST`
-   `LABEL`
-   `NO_ACTION`
-   `REVIEW`

Requirements:

-   Explicit user decisions take precedence over AI suggestions.
-   Conflicting rules must be detected.
-   Blocking requires explicit user approval.
-   Junk messages should be recoverable.
-   AI must not permanently delete messages.
-   A category must be validated before assignment.
-   Preserve manual overrides.
-   Record why a decision was made.

Android blocking must be implemented within the capabilities of the
app's SMS role and the relevant Android version. Local filtering or
quarantine is not the same as preventing carrier delivery.

------------------------------------------------------------------------

## 10. Recommended Kotlin package structure

``` text
domain/
├── rules/
│   ├── NumberGroup.kt
│   ├── NumberEntry.kt
│   ├── ContentRule.kt
│   ├── ContentGroup.kt
│   ├── CombinedRule.kt
│   ├── RuleCondition.kt
│   ├── RuleAction.kt
│   └── RuleEngine.kt
│
├── classification/
│   ├── ClassificationController.kt
│   ├── ClassificationMode.kt
│   ├── ClassificationResult.kt
│   ├── ClassificationSource.kt
│   ├── ConfidencePolicy.kt
│   ├── ClassificationContext.kt
│   └── DecisionResolver.kt
│
├── discovery/
│   ├── DiscoveryEngine.kt
│   ├── UnknownSender.kt
│   ├── UnknownContentPattern.kt
│   ├── DiscoveryObservation.kt
│   └── DiscoveryReviewStatus.kt
│
├── learning/
│   ├── LearningEngine.kt
│   ├── UserFeedback.kt
│   ├── ClassificationHistory.kt
│   ├── PatternMemory.kt
│   └── RuleSuggestionEngine.kt
│
└── pipeline/
    ├── SmsPipeline.kt
    ├── MessageAnalyzer.kt
    └── ClassificationPipeline.kt

data/
├── database/
│   ├── NumberGroupDao.kt
│   ├── NumberEntryDao.kt
│   ├── ContentRuleDao.kt
│   ├── CombinedRuleDao.kt
│   ├── DiscoveryDao.kt
│   └── LearningDao.kt
│
├── repository/
│   ├── RulesRepository.kt
│   ├── DiscoveryRepository.kt
│   ├── ClassificationRepository.kt
│   └── LearningRepository.kt
│
└── migration/
    └── RulesMigration.kt

ui/
└── screens/
    └── rules/
        ├── RulesDashboardScreen.kt
        ├── NumberGroupsScreen.kt
        ├── ContentRulesScreen.kt
        ├── CombinedRulesScreen.kt
        ├── NewUnrecognizedScreen.kt
        ├── ClassificationControlScreen.kt
        └── RuleEditorScreen.kt
```

Adapt these names to the existing repository rather than creating
duplicate implementations of components that already exist.

------------------------------------------------------------------------

## 11. Database design

Use Room with explicit entities, indexes, foreign keys, type converters,
and migrations.

Recommended tables:

  -----------------------------------------------------------------------
  Table                               Purpose
  ----------------------------------- -----------------------------------
  `number_groups`                     Number group definitions

  `number_entries`                    Numbers and sender IDs

  `content_groups`                    Reusable content collections

  `content_rules`                     Keywords and matching conditions

  `combined_rules`                    References to number and content
                                      groups

  `discovery_observations`            Unknown sender/content observations

  `classification_history`            Classification decisions and their
                                      sources

  `user_feedback`                     Accepted and corrected decisions

  `learning_patterns`                 Approved reusable patterns

  `classification_settings`           AI/Balanced/Manual mode and
                                      thresholds
  -----------------------------------------------------------------------

Suggested relationships:

``` mermaid
erDiagram
    NUMBER_GROUPS ||--o{ NUMBER_ENTRIES : contains
    CONTENT_GROUPS ||--o{ CONTENT_RULES : contains
    NUMBER_GROUPS ||--o{ COMBINED_RULES : references
    CONTENT_GROUPS ||--o{ COMBINED_RULES : references
    DISCOVERY_OBSERVATIONS ||--o{ USER_FEEDBACK : receives
    CLASSIFICATION_HISTORY ||--o{ USER_FEEDBACK : records
    USER_FEEDBACK ||--o{ LEARNING_PATTERNS : informs
```

Also support discovery observations that do not yet have a known sender
or content-rule relationship.

Use indexes for normalized sender identifiers, group IDs, enabled
states, and discovery review status.

------------------------------------------------------------------------

## 12. Rules UI

Replace the oversized Rules screen with a compact dashboard containing:

1.  Classification Control.
2.  Number Groups.
3.  SMS Content Rules.
4.  Combined Rules.
5.  New & Unrecognized.
6.  Learning History.

Use:

-   Expandable and collapsible groups.
-   Searchable, lazy-loaded number lists.
-   Bulk selection and actions.
-   Reusable group and rule editors.
-   Pending-review counts.
-   Clear action labels.
-   A visible explanation of why a message was classified.
-   Separate controls for editing a rule and editing its underlying
    group.

Do not display every number as a separate rule.

------------------------------------------------------------------------

## 13. Functional requirements

  -----------------------------------------------------------------------
  Feature                             Requirement
  ----------------------------------- -----------------------------------
  Number normalization                Normalize international numbers and
                                      sender IDs without incorrectly
                                      merging identities

  Duplicate prevention                Prevent duplicate entries within a
                                      group

  Group reuse                         Multiple rules can reference one
                                      group

  Bulk operations                     Move, merge, remove, and reassign
                                      multiple numbers

  Rule simulation                     Test rules against historical
                                      messages before enabling

  Rule versioning                     Preserve changes and support
                                      rollback

  Learning transparency               Explain why AI suggested a category

  Privacy                             Keep analysis and learning local by
                                      default

  Performance                         Index sender identifiers and avoid
                                      loading entire lists

  Migration                           Preserve existing rules and user
                                      decisions
  -----------------------------------------------------------------------

------------------------------------------------------------------------

## 14. Acceptance criteria

The redesign is complete only when these scenarios pass:

1.  Adding 500 phone numbers to Promotional Senders creates one group,
    not 500 rules.
2.  A known bank sender can send transaction messages and OTP messages
    into different categories.
3.  An unknown sender appears once in New & Unrecognized, even after
    multiple messages.
4.  A known sender with unfamiliar content creates a new content
    observation without duplicating its number.
5.  An unknown sender with known content can be classified by content
    without automatically trusting the sender.
6.  In Manual mode, unmatched messages await user decisions.
7.  In Balanced mode, AI handles unmatched messages but escalates
    uncertain results.
8.  In AI mode, high-confidence classifications can be automatic within
    the user's safety restrictions.
9.  Changing a sender's group updates all combined rules referencing
    that group.
10. A user correction updates learning data without silently changing
    unrelated rules.
11. Conflicting rules never produce arbitrary actions.
12. Existing individual rules migrate without losing their behavior,
    priorities, exceptions, or enabled states.
13. AI cannot create or activate permanent blocking rules without
    explicit user approval.
14. Junk messages remain recoverable.
15. The Rules screen remains usable with thousands of sender entries.

------------------------------------------------------------------------

## 15. Development phases

  --------------------------------------------------------------------------
  Phase                   Work                       Priority
  ----------------------- -------------------------- -----------------------
  1                       Inspect current            Critical
                          RuleEngine, Classifier,    
                          Pipeline, Room entities,   
                          repositories, and Rules UI 

  2                       Implement NumberGroup and  Critical
                          NumberEntry                

  3                       Implement ContentRule and  Critical
                          ContentGroup               

  4                       Implement CombinedRule and Critical
                          reusable references        

  5                       Implement New &            Critical
                          Unrecognized discovery     

  6                       Implement                  Critical
                          ClassificationController   
                          and three modes            

  7                       Implement conflict         Critical
                          resolution and safety      
                          policies                   

  8                       Migrate existing           Critical
                          individual-number rules    

  9                       Build the redesigned Rules High
                          dashboard                  

  10                      Implement user feedback    High
                          and LearningEngine         

  11                      Add confidence calibration High
                          and rule suggestions       

  12                      Add simulation, history,   High
                          rollback, and regression   
                          testing                    
  --------------------------------------------------------------------------

Do not implement AI learning before the underlying rule, discovery, and
data structures are stable.

------------------------------------------------------------------------

## 16. Instructions for the coding agent

First inspect the existing repository and identify the current:

-   RuleEngine.
-   Classifier.
-   Pipeline.
-   Room entities and DAOs.
-   Repositories.
-   Rules UI.
-   Category management.
-   People and sender-management logic.
-   Existing AI classification implementation.

Map the current implementation to this proposed architecture before
changing code.

Then:

1.  Produce an architecture gap analysis.
2.  Identify components that can be reused.
3.  Identify data-model changes and migration risks.
4.  Produce a dependency graph and implementation plan.
5.  Implement database changes and migrations first.
6.  Implement and test the deterministic RuleEngine.
7.  Implement discovery and classification control.
8.  Integrate AI learning and user feedback.
9.  Replace the Rules UI.
10. Run regression tests for existing SMS processing and category
    behavior.

Do not delete working functionality merely to simplify the redesign.

Do not introduce unnecessary cloud services or dependencies.

Keep the application offline-first and preserve existing user data.

The final result must be a maintainable, reusable, group-based rules
system with an adjustable AI/Balanced/Manual classification controller
and a dedicated New & Unrecognized discovery mechanism.

## Core architectural principle

**The user creates a behavior once, collects as many numbers as
necessary under that behavior, reuses the same collections across rules,
and teaches the classifier through approved decisions.**

The New & Unrecognized system is the bridge between incoming SMS, AI
learning, and user-defined rules. It allows the application to improve
its handling of new senders and unfamiliar message types without
continuously expanding the Rules section.
