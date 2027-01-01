package de.oth.swgigbackend.floor.application;

/** Thrown when a table should get fewer seats than guests are sitting at it right now. */
public class SeatsBelowGuestsException extends RuntimeException {
    public SeatsBelowGuestsException(int seatedGuests) {
        super("Am Tisch sitzen gerade " + seatedGuests + " Gäste. Er braucht mindestens so viele Plätze.");
    }
}
