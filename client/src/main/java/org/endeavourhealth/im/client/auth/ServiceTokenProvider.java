package org.endeavourhealth.im.client.auth;

/**
 * Supplies the bearer token IMClient sends to the IM API (machine-to-machine). The default is
 * {@link CasdoorServiceTokenProvider}, configured from the {@code information-model} / {@code api-internal} config
 * row; an application that already has a Casdoor service identity can pass its own with
 * {@link org.endeavourhealth.im.client.IMClient#setTokenProvider(ServiceTokenProvider)}.
 */
public interface ServiceTokenProvider {

    String getAccessToken() throws Exception;

    /** Drop any cached token, e.g. after the IM API rejected it with a 401. */
    void invalidate();
}
