package org.molgenis.emx2;

/** The query asks for something that the role of the user does not allow. */
public class PermissionDeniedException extends MolgenisException {

  public PermissionDeniedException(String message) {
    super(message);
  }
}
