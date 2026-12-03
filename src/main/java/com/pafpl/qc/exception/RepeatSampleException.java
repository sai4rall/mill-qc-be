package com.pafpl.qc.exception;

import com.pafpl.qc.dto.SampleDtos.EarlierSample;

import java.util.List;

/** The truck's sample was already collected today: answered with 409, the earlier samples, and code SAMPLE_ALREADY_COLLECTED. */
public class RepeatSampleException extends RuntimeException {
    private final transient List<EarlierSample> earlier;

    public RepeatSampleException(String message, List<EarlierSample> earlier) {
        super(message);
        this.earlier = earlier;
    }

    public List<EarlierSample> getEarlier() { return earlier; }
}
