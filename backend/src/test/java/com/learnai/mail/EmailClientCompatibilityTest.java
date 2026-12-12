package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Story #159 : rendu des emails HTML dans les principaux clients de messagerie, SIMULÉ ({@link EmailClients}) pour
 * chaque modèle en français et en anglais : chaque texte reste lisible (AA) sur le fond que le client peint vraiment,
 * le dégradé de l'en-tête retombe sur une couleur pleine sans dégradé CSS, Outlook pour Windows garde la largeur de
 * 600 px et des polices installées, les liens restent soulignés et cliquables, toute propriété CSS employée a été
 * évaluée.
 */
class EmailClientCompatibilityTest {

    private static final DesignTokens TOKENS = DesignTokens.load();
    private static final Pattern LINK = Pattern.compile("<a ([^>]*)>");

    private static String token(String name) {
        return TOKENS.value("light", name).orElseThrow();
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "fr"})
    void everyCssPropertyOfTheEmailsHasBeenEvaluatedForTheMailClients(String language) {
        for (Map.Entry<String, String> email : EmailHtmlTest.allEmails(language).entrySet()) {
            assertThat(EmailClients.EVALUATED_PROPERTIES).as(email.getKey()
                    + ": evaluate the support of every new CSS property on caniemail.com, then list it")
                    .containsAll(EmailClients.properties(email.getValue()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "fr"})
    void everyTextStaysReadableOnTheBackgroundEachClientReallyPaints(String language) {
        for (EmailClients.Client client : EmailClients.ALL) {
            for (Map.Entry<String, String> email : EmailHtmlTest.allEmails(language).entrySet()) {
                String rendered = EmailClients.render(client, email.getValue());
                List<EmailHtmlTest.TextRun> runs = EmailHtmlTest.textRuns(rendered);
                assertThat(runs).as(client.name() + " " + email.getKey()).isNotEmpty();
                for (EmailHtmlTest.TextRun run : runs) {
                    assertThat(run.color()).as("%s %s: colour of « %s »", client.name(), email.getKey(), run.text())
                            .isNotNull();
                    assertThat(run.backgrounds()).as("%s %s: background of « %s »", client.name(), email.getKey(),
                            run.text()).isNotEmpty();
                    for (String background : run.backgrounds()) {
                        assertThat(EmailHtmlTest.contrast(run.color(), background))
                                .as("%s %s (%s): « %s » %s on %s", client.name(), email.getKey(), language, run.text(),
                                        run.color(), background)
                                .isGreaterThanOrEqualTo(4.5);
                    }
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "fr"})
    void theHeaderGradientFallsBackToASolidColourWhereGradientsAreNotSupported(String language) {
        for (EmailClients.Client client : EmailClients.ALL) {
            for (Map.Entry<String, String> email : EmailHtmlTest.allEmails(language).entrySet()) {
                String rendered = EmailClients.render(client, email.getValue());
                Map<String, String> header = EmailClients.stylesOf(rendered, "data-email=\"header\"");
                assertThat(header.get("background-color")).as(client.name() + " " + email.getKey())
                        .isEqualTo(token("gradient-header-start"))
                        .isNotEqualTo(token("color-surface")).isNotEqualTo(token("color-background"));
                assertThat(rendered).contains("data-email=\"header\" bgcolor=\"" + token("gradient-header-start") + "\"");
                if (client.gradients()) {
                    assertThat(header.get("background-image")).isEqualTo(token("gradient-header"));
                } else {
                    assertThat(header).as(client.name() + ": no gradient, the solid colour shows")
                            .doesNotContainKey("background-image");
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "fr"})
    void outlookForWindowsKeepsTheContentWidthAndUsesInstalledFonts(String language) {
        for (Map.Entry<String, String> email : EmailHtmlTest.allEmails(language).entrySet()) {
            String outlook = EmailClients.render(EmailClients.OUTLOOK_WINDOWS, email.getValue());
            // max-width ignoré : la table fantôme de 600 px entoure l'en-tête ET le contenu
            int ghost = outlook.indexOf("<table role=\"presentation\" width=\"" + EmailHtml.CONTENT_WIDTH + "\"");
            assertThat(ghost).as(email.getKey()).isPositive()
                    .isLessThan(outlook.indexOf("data-email=\"header\""));
            assertThat(outlook.indexOf("</td></tr></table>", outlook.indexOf("data-email=\"content\""))).isPositive();
            assertThat(outlook).doesNotContain("max-width");
            for (EmailClients.FontRun run : EmailClients.fonts(outlook)) {
                assertThat(EmailClients.WINDOWS_FONTS).as("%s: Outlook font of « %s »", email.getKey(), run.text())
                        .contains(run.firstFont());
                if (run.code()) {
                    assertThat(run.firstFont()).isEqualTo(EmailClients.firstFamily(EmailHtml.OUTLOOK_MONO_FONT));
                }
            }
            // les autres clients ne voient ni la table fantôme ni la feuille d'Outlook, et gardent la charte
            String gmail = EmailClients.render(EmailClients.GMAIL, email.getValue());
            assertThat(gmail).doesNotContain("width=\"" + EmailHtml.CONTENT_WIDTH + "\"").doesNotContain("<style")
                    .contains("max-width:" + EmailHtml.CONTENT_WIDTH + "px");
            assertThat(EmailClients.fonts(gmail)).extracting(EmailClients.FontRun::firstFont)
                    .contains(EmailClients.firstFamily(token("font-family-heading")),
                            EmailClients.firstFamily(token("font-family-base")));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "fr"})
    void everyFontStackEndsWithAGenericFamilyAndEveryLinkStaysUnderlinedInEveryClient(String language) {
        for (String name : List.of("font-family-base", "font-family-heading", "font-family-mono")) {
            List<String> families = EmailClients.families(token(name));
            assertThat(families.get(families.size() - 1)).as(name).isIn("sans-serif", "serif", "monospace");
        }
        for (EmailClients.Client client : EmailClients.ALL) {
            for (Map.Entry<String, String> email : EmailHtmlTest.allEmails(language).entrySet()) {
                Matcher link = LINK.matcher(EmailClients.render(client, email.getValue()));
                int links = 0;
                while (link.find()) {
                    links++;
                    assertThat(link.group(1)).as("%s %s", client.name(), email.getKey())
                            .contains("href=\"https://").contains("text-decoration:underline");
                }
                assertThat(links).as(client.name() + " " + email.getKey()).isPositive();
            }
        }
    }
}
