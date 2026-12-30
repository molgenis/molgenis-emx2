package org.molgenis.emx2;

/** The server cannot answer now: all places are taken, or the time limit passed. HTTP 503. */
public class ServerBusyException extends MolgenisException {

  public ServerBusyException(String message) {
    super(message);
  }
}
