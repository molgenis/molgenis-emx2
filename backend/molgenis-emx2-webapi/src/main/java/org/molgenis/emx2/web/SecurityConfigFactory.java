package org.molgenis.emx2.web;

import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.Constants.OIDC_CALLBACK_PATH;

import com.nimbusds.oauth2.sdk.auth.ClientAuthenticationMethod;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.utils.EnvironmentProperty;
import org.pac4j.core.client.Clients;
import org.pac4j.core.config.Config;
import org.pac4j.core.profile.factory.ProfileManagerFactory;
import org.pac4j.javalin.JavalinContextFactory;
import org.pac4j.jee.context.session.JEESessionStoreFactory;
import org.pac4j.oidc.client.OidcClient;
import org.pac4j.oidc.config.OidcConfiguration;

public class SecurityConfigFactory {

  private static final String DEFAULT_CALLBACK_URL = "http://localhost:8080";

  private final String oidcClientSecret =
      (String)
          EnvironmentProperty.getParameter(Constants.MOLGENIS_OIDC_CLIENT_SECRET, null, STRING);
  public static String OIDC_CLIENT_NAME =
      (String)
          EnvironmentProperty.getParameter(
              Constants.MOLGENIS_OIDC_CLIENT_NAME, "MolgenisAuth", STRING);
  private String oidcDiscoveryURI =
      (String)
          EnvironmentProperty.getParameter(
              Constants.MOLGENIS_OIDC_DISCOVERY_URI,
              "https://auth1.molgenis.net/realms/Molgenis/.well-known/openid-configuration",
              STRING);
  private String callbackUrl =
      firstNotBlank(
          (String)
              EnvironmentProperty.getParameter(Constants.MOLGENIS_OIDC_CALLBACK_URL, null, STRING),
          (String) EnvironmentProperty.getParameter(Constants.MOLGENIS_SERVICE_URL, null, STRING));

  private static String firstNotBlank(String... values) {
    for (String value : values) {
      if (value != null && !value.isBlank()) {
        return value;
      }
    }
    return DEFAULT_CALLBACK_URL;
  }

  private Boolean unsignedToken =
      (Boolean)
          EnvironmentProperty.getParameter(Constants.MOLGENIS_OIDC_UNSIGNED_TOKEN, false, BOOL);

  public Config build() {
    final OidcConfiguration oidcConfiguration = new OidcConfiguration();
    String oidcClientId =
        (String) EnvironmentProperty.getParameter(Constants.MOLGENIS_OIDC_CLIENT_ID, null, STRING);
    oidcConfiguration.setClientId(oidcClientId);
    oidcConfiguration.setSecret(oidcClientSecret);
    oidcConfiguration.setDiscoveryURI(oidcDiscoveryURI);
    oidcConfiguration.setAllowUnsignedIdTokens(unsignedToken);
    oidcConfiguration.setClientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST);

    final OidcClient oidcClient = new OidcClient(oidcConfiguration);
    oidcClient.setName(OIDC_CLIENT_NAME);

    final Clients clients = new Clients("/" + OIDC_CALLBACK_PATH, oidcClient);
    clients.setUrlResolver(new CallbackHostUrlResolver(callbackUrl));

    Config config = new Config(clients);
    config.setHttpActionAdapter(JavalinCustomHttpActionAdapter.INSTANCE);
    config.setWebContextFactory(JavalinContextFactory.INSTANCE);
    config.setSessionStoreFactory(JEESessionStoreFactory.INSTANCE);
    config.setProfileManagerFactory(ProfileManagerFactory.DEFAULT);
    return config;
  }
}
