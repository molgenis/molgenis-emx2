package org.molgenis.emx2.web.controllers;

import static org.molgenis.emx2.web.SecurityConfigFactory.OIDC_CLIENT_NAME;

import io.javalin.http.Context;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.utils.BasePath;
import org.molgenis.emx2.web.ApplicationCachePerUser;
import org.molgenis.emx2.web.MolgenisSessionHandler;
import org.molgenis.emx2.web.SecurityConfigFactory;
import org.pac4j.core.client.Client;
import org.pac4j.core.config.Config;
import org.pac4j.core.context.CallContext;
import org.pac4j.core.context.WebContext;
import org.pac4j.core.context.session.SessionStore;
import org.pac4j.core.engine.CallbackLogic;
import org.pac4j.core.engine.DefaultCallbackLogic;
import org.pac4j.core.exception.http.HttpAction;
import org.pac4j.core.exception.http.RedirectionAction;
import org.pac4j.core.profile.ProfileManager;
import org.pac4j.core.profile.UserProfile;
import org.pac4j.core.util.Pac4jConstants;
import org.pac4j.javalin.JavalinFrameworkParameters;
import org.pac4j.javalin.JavalinHttpActionAdapter;
import org.pac4j.javalin.JavalinWebContext;
import org.pac4j.jee.context.session.JEESessionStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OIDCController {

  private static final Logger logger = LoggerFactory.getLogger(OIDCController.class);

  private Config securityConfig;
  private final SessionStore sessionStore;

  public OIDCController() {
    this.securityConfig = new SecurityConfigFactory().build();
    this.sessionStore = new JEESessionStore();
  }

  public void reloadConfig() {
    this.securityConfig = new SecurityConfigFactory().build();
  }

  public void handleLoginRequest(Context ctx) {
    WebContext context =
        securityConfig.getWebContextFactory().newContext(new JavalinFrameworkParameters(ctx));
    sessionStore.set(context, Pac4jConstants.REQUESTED_URL, ctx.queryParams("redirect"));
    final Client client =
        securityConfig
            .getClients()
            .findClient(OIDC_CLIENT_NAME)
            .orElseThrow(
                () ->
                    new MolgenisException(
                        "Expected OIDC client not found in security configuration"));
    HttpAction action;
    try {
      Optional<RedirectionAction> redirectionAction =
          client.getRedirectionAction(new CallContext(context, sessionStore));
      if (redirectionAction.isEmpty()) {
        throw new MolgenisException("Expected OIDC redirection action not found");
      }
      action = redirectionAction.get();

    } catch (final HttpAction e) {
      action = e;
    }
    JavalinHttpActionAdapter.INSTANCE.adapt(action, context);
  }

  public void handleLoginCallback(Context ctx) {
    final JavalinWebContext context = new JavalinWebContext(ctx);
    JavalinFrameworkParameters parameters = new JavalinFrameworkParameters(ctx);

    Optional<Object> requestedUrlList = sessionStore.get(context, Pac4jConstants.REQUESTED_URL);
    final CallbackLogic callbackLogic = DefaultCallbackLogic.INSTANCE;
    callbackLogic.perform(securityConfig, null, false, OIDC_CLIENT_NAME, parameters);

    final ProfileManager manager = new ProfileManager(context, sessionStore);
    Optional<UserProfile> oidcProfile = manager.getProfile();

    if (oidcProfile.isEmpty()) {
      logger.error("OIDC sign in failed, no profile found");
      ctx.status(500);
      ctx.redirect(BasePath.get() + "/");
      return;
    }

    Object email = oidcProfile.get().getAttribute("email");
    if (email == null || email.toString().isBlank()) {
      logger.error("OIDC sign in failed, email claim is empty");
      ctx.status(500);
      ctx.redirect(BasePath.get() + "/");
      return;
    }

    Username user = new Username(email.toString());
    Database database = ApplicationCachePerUser.getInstance().getDatabaseForUser(ctx);
    if (!database.hasUser(user)) {
      logger.info("Add new OIDC user({}) to database", user);
      database.addUser(user);
    }
    new MolgenisSessionHandler(ctx.req()).createSession(user);
    logger.info("OIDC sign in for user: {}", user);

    ctx.status(302);

    if (requestedUrlList.isPresent()) {
      List<String> requestedUrl = (ArrayList<String>) requestedUrlList.get();
      String location = (requestedUrl.size() == 1) ? requestedUrl.get(0) : BasePath.get() + "/";
      logger.info("redirect using OIDC requested URL: {}", location);
      ctx.redirect(location);
    } else {
      ctx.redirect(BasePath.get() + "/");
    }
  }
}
