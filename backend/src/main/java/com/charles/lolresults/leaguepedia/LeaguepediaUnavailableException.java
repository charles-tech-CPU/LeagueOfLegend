package com.charles.lolresults.leaguepedia;

/** Leaguepedia injoignable ou qui refuse les requetes (limitation de debit) : import a relancer plus tard. */
public class LeaguepediaUnavailableException extends RuntimeException {

    public LeaguepediaUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
