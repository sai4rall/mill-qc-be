package com.pafpl.qc.dto;

/**
 * Allowed characters of the text fields, shared by every request (the screens check the same rules while typing).
 * Optional fields may also be empty; spaces around a value are allowed (the server trims them). Telugu and Hindi letters count as letters.
 */
public final class Rules {
    private Rules() {}

    /** A person's name: letters, spaces and . ' ( ) - (e.g. "Management (view only)"). */
    public static final String PERSON = "^\\s*$|^\\s*[\\p{L}\\p{M}][\\p{L}\\p{M} .'()-]*$";
    public static final String PERSON_MSG = "Use only letters, spaces and . ' ( ) -";

    /** A name or label (unit, organization, variety, process, list item): letters, digits, spaces and . , ( ) / & + ' # - */
    public static final String LABEL = "^\\s*$|^\\s*[\\p{L}\\p{M}\\p{N}][\\p{L}\\p{M}\\p{N} .,()/&+'#-]*$";
    public static final String LABEL_MSG = "Use only letters, digits, spaces and . , ( ) / & + ' # -";

    /** A line code such as RM-1 or IP-4. */
    public static final String CODE = "^\\s*[A-Za-z0-9][A-Za-z0-9/-]*\\s*$";
    public static final String CODE_MSG = "Use only letters, digits, dash or slash (e.g. RM-1)";

    /** Batch, dryer and silo numbers: letters, digits, spaces and , / & + - */
    public static final String NUMBERING = "^\\s*$|^\\s*[\\p{L}\\p{N}][\\p{L}\\p{N} ,/&+-]*$";
    public static final String NUMBERING_MSG = "Use only letters, digits, spaces and , / & + -";

    /** Free text (remarks): anything but < > and control characters. */
    public static final String FREE_TEXT = "^[^<>\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]*$";
    public static final String FREE_TEXT_MSG = "Remarks cannot contain < or >";

    /** A truck number as typed: letters, digits, spaces and dashes (e.g. AP 39 TA 1234, AP39-TA-1234). */
    public static final String TRUCK = "^\\s*[A-Za-z0-9][A-Za-z0-9 -]*\\s*$";
    public static final String TRUCK_MSG = "Truck number: use only letters, digits, spaces or dashes (e.g. AP 39 TA 1234)";

    /** A reading key (finalBroken …). */
    public static final String PARAM = "^[A-Za-z][A-Za-z0-9]{0,39}$";
}
