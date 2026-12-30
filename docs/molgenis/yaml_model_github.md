# Work on a model in GitHub from MOLGENIS

You can keep a [YAML model](yaml_model_format.md) in a GitHub repository and use MOLGENIS as its
editor. You check the model out into a schema, change it in the schema, and propose your changes
back to the repository as a pull request. Reviewers read the pull request on GitHub, as they would
for code.

!> This page describes a proposed workflow. No MOLGENIS release has it yet.

## How this works

- The schema in MOLGENIS is the truth. While you work, your changes are live in the schema.
- GitHub is where changes are proposed, reviewed and kept. A model changes in GitHub only when a
  maintainer merges a pull request.
- MOLGENIS keeps no git repository of its own. It remembers which repository, branch or release and
  commit a schema came from, and the files as they were at that commit. When you push, MOLGENIS
  writes the schema back into those files, and sends only the files that changed.
- Every table and column has one origin: a repository, a release and a file. A change goes to the
  repository it came from. A change to a column that your model imports from a shared repository
  goes to that shared repository.
- A schema checked out from one flat model file pushes back to that one file, in your own
  repository.
- MOLGENIS never merges, rebases or publishes a release. You and the maintainers do that on GitHub.

## Before you start

- You are a Schema Manager of the schema.
- You have a GitHub account, and you sign in to GitHub from MOLGENIS. MOLGENIS acts on GitHub as you,
  so the pull requests are yours.
- The model is in a GitHub repository, as YAML model files.

## Check out a model into a schema

1. Choose the repository.
2. Choose a release, or a branch to work on.
3. If you want example data in the schema, choose to load the demo data too.

MOLGENIS applies the model to the schema, and loads the data that the model lists under `data:`. The
schema shows the release or the branch it came from. A schema on a branch shows that it is not on a
release.

## Edit the model

Change the model in the schema editor, as for any schema. Each change applies to the schema at once,
so you can try it with real data before you propose it.

## Review your changes

Before you push, MOLGENIS shows every file you changed:

- the repository the file goes to,
- the YAML diff that the pull request will hold.

Discard a change you do not want to propose. A push sends model files only, never data.

## Propose your changes as a pull request

Push your changes. MOLGENIS opens one pull request for each repository that your changes go to. If
you changed a column of the shared model and a column of your own model, you get two pull requests,
one in each repository.

After review, change the schema again and push again. MOLGENIS adds a commit to the same pull
request. When a maintainer merges it, the schema is no longer linked to that pull request, and your
next push opens a new one.

If someone changed the same lines on GitHub in the meantime, GitHub shows the conflict in the pull
request. Solve it there.

## Upgrade to a newer release

1. Choose a newer release from the list of releases of the repository.
2. Look at what changes, then apply it.

Everything the schema took from the repository now comes from the new release. Your own tables and
columns stay. Apply reports an error when the new definitions do not fit the data in the schema, the
same as for any change to a schema in use.

## Keep your own version of a shared column

Sometimes a site needs a column of the shared model to work differently. Leave the shared column out
of your model, and define your own with the same name. Its origin is then your repository, so your
pushes go there, and an upgrade does not overwrite it.

## Ways to work together

| You want to | Do this |
|---|---|
| Use one shared model at several sites | Each site imports the shared model from a release, with `sources:`. Each site upgrades when it is ready. |
| Add to a shared model for your own site | Import the shared model, and add your own tables and columns in your own repository. |
| Improve the shared model for everyone | Change the shared column in your schema, and push. The pull request goes to the shared repository. |
