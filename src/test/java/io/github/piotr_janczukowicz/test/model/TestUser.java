package io.github.piotr_janczukowicz.test.model;

public record TestUser(long id, String login) {

    public static final TestUser OCTOCAT = new TestUser(1, "octocat");
}
