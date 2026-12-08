package app.smsorganizer.domain.classification

/**
 * Who is allowed to sort messages that no approved rule resolves.
 * AI = AI decides when confident. BALANCED = rules first, then AI as configured (default). MANUAL = you decide, AI only suggests.
 */
enum class ClassificationMode { AI, BALANCED, MANUAL }
