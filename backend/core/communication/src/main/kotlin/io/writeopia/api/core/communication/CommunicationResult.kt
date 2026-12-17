package io.writeopia.api.core.communication

/** What became of an event, which decides whether Pub/Sub delivers it again. */
enum class CommunicationResult {
    /** The person was written to: ack. */
    SENT,

    /** Sending failed (Mailgun down, ...): don't ack, so Pub/Sub delivers it again. */
    FAILED,

    /** The event can't be read or has no address: ack, since no retry can fix it. */
    MALFORMED,
}
