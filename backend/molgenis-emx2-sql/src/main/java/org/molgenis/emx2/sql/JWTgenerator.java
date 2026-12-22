package org.molgenis.emx2.sql;

import static java.util.Objects.requireNonNull;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Calendar;
import java.util.Date;
import java.util.Optional;
import org.molgenis.emx2.*;
import org.molgenis.emx2.utils.RandomString;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class JWTgenerator {
  // 32 bytes / 256 bit, the minimum for HS256
  public static final int SHARED_SECRET_LENGTH = 32;
  private static final Logger logger = LoggerFactory.getLogger(JWTgenerator.class);
  private static final String INVALID_TOKEN = "Invalid token or token expired";

  private static MACSigner signer;
  private static JWSVerifier verifier;

  private JWTgenerator() {
    // no instances
  }

  /** Generates a shared secret strong enough to sign tokens with (see {@link #init}). */
  public static String generateSharedSecret() {
    return new RandomString(SHARED_SECRET_LENGTH).nextString();
  }

  private static void init(Database database) {
    try {
      requireNonNull(database);
      byte[] sharedSecret = database.resolveJwtSharedSecret().getBytes();
      // check enough bytes
      if (sharedSecret.length < SHARED_SECRET_LENGTH) {
        throw new MolgenisException(
            Constants.MOLGENIS_JWT_SHARED_SECRET
                + " was not secure enough, should be 32 bytes/256bit");
      }

      // Create HMAC signer
      signer = new MACSigner(sharedSecret);
      verifier = new MACVerifier(sharedSecret);
    } catch (Exception kle) {
      throw new MolgenisException(kle.getMessage());
    }
  }

  /*Token should either have id */
  public static String createNamedTokenForUser(Database db, Username user, String tokenId) {
    Calendar c = Calendar.getInstance();
    c.setTime(new Date());
    // no enddate for these tokens (100 years), but lets put a century so code checking date does
    // work
    // future enhancement is to make duration configurable
    c.add(Calendar.YEAR, 100);
    String token = createNamedTokenForUser(db, user, tokenId, c.getTime());
    // add token to user settings
    db.getUser(user).addToken(tokenId);
    return token;
  }

  /* Temporary token has an expiration time */
  public static String createTemporaryToken(Database db, Username user) {
    return createNamedTokenForUser(
        // half our in future, is 30 * 60 * 1000 milliseconds
        db, user, "temporary", Date.from(Instant.now().plus(30, ChronoUnit.MINUTES)));
  }

  public static String createTemporaryToken(Database db) {
    return createTemporaryToken(db, db.getActiveUsername());
  }

  private static String createNamedTokenForUser(
      Database db, Username user, String tokenId, Date expirationTime) {
    requireNonNull(user);
    requireNonNull(tokenId);
    requireNonNull(expirationTime);
    if (!ADMIN_USER.equals(db.getActiveUsername()) && !db.getActiveUsername().equals(user)) {
      throw new MolgenisException("Cannot create token for other users unless admin");
    }
    try {
      if (signer == null) {
        init(db);
      }
      // Prepare JWT with claims set
      JWTClaimsSet claimsSet =
          new JWTClaimsSet.Builder()
              .subject(user.value())
              .jwtID(tokenId)
              .issueTime(new Date())
              .expirationTime(expirationTime)
              .build();

      SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claimsSet);

      // Apply the HMAC protection
      signedJWT.sign(signer);

      // Serialize to compact form, produces something like
      // eyJhbGciOiJIUzI1NiJ9.SGVsbG8sIHdvcmxkIQ.onO9Ihudz3WkiauDO2Uhyuz0Y18UASXlSc1eS0NkWyA
      return signedJWT.serialize();
    } catch (JOSEException je) {
      throw new MolgenisException(je.getMessage());
    }
  }

  public static Username getUserFromToken(Database database, String token) {
    JWTClaimsSet claims = verifiedClaims(database, token, true);
    if (claims == null) {
      throw new MolgenisException(INVALID_TOKEN);
    }
    return userOf(database, claims);
  }

  /**
   * Empty when this server did not sign the token; throws when it did, but the token is invalid.
   */
  public static Optional<Username> findUserFromToken(Database database, String token) {
    JWTClaimsSet claims = verifiedClaims(database, token, false);
    return claims == null ? Optional.empty() : Optional.of(userOf(database, claims));
  }

  private static JWTClaimsSet verifiedClaims(
      Database database, String token, boolean warnOnFailure) {
    try {
      SignedJWT signedJWT = SignedJWT.parse(token);
      JWTClaimsSet claims = signedJWT.getJWTClaimsSet();
      if (signer == null) {
        init(database);
      }
      if (claims.getExpirationTime() != null
          && claims.getJWTID() != null
          && claims.getSubject() != null
          && signedJWT.verify(verifier)) {
        return claims;
      }
    } catch (ParseException | JOSEException e) {
      if (warnOnFailure) {
        logger.warn("Token could not be read or verified. tokenLength={}", token.length(), e);
      } else {
        logger.debug("Token could not be read or verified. tokenLength={}", token.length());
      }
    }
    return null;
  }

  private static Username userOf(Database database, JWTClaimsSet claims) {
    String tokenId = claims.getJWTID();
    Date expirationTime = claims.getExpirationTime();
    User user = database.getUser(new Username(claims.getSubject()));
    if (user != null
        && new Date().before(expirationTime)
        && isLive(user, tokenId, expirationTime)) {
      return user.getUsername();
    }
    logger.info(
        "Token rejected: expired, revoked or user unknown. jwtId={} user={}",
        tokenId,
        claims.getSubject());
    throw new MolgenisException(INVALID_TOKEN);
  }

  private static boolean isLive(User user, String tokenId, Date expirationTime) {
    if ("temporary".equals(tokenId)) {
      return expirationTime.before(Date.from(Instant.now().plus(30, ChronoUnit.MINUTES)));
    }
    return user.hasToken(tokenId);
  }
}
