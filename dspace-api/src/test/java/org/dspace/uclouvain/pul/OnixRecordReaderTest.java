/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.uclouvain.pul;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * {@link OnixRecordReader} on the sample records: what the import needs to decide is read from the DIM.
 */
public class OnixRecordReaderTest {

    private static final Path STYLESHEET = Path.of("..", "dspace", "config", "crosswalks", "onix-submission.xsl");
    private static final Path SAMPLES = Path.of("src", "test", "data", "pul");

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final OnixRecordReader reader = new OnixRecordReader(STYLESHEET.toFile());

    @Test
    public void readsIdentifiersTitleAndNotificationType() throws Exception {
        OnixRecord record = only(reader.read(SAMPLES.resolve("29303100021680.xml").toFile()));
        assertEquals("29303100021680", record.gcoi());
        assertEquals(List.of("9782875584533", "9782875584526"), record.isbns());
        assertTrue(record.title().startsWith("Mons dans la tourmente"));
        assertEquals("03", record.notificationType());
        assertFalse(record.isDeletion());
        assertFalse(record.unnamedContributors());
        // HIGHQ (1000 px) and THUMBNAIL (125 px) are offered: the smallest is kept
        assertEquals("https://pul.uclouvain.be/resources/titles/29303100021680/images/"
            + "477bdb55b231264bb53a7942fd84254d/THUMBNAIL/9782875584533.jpg", record.coverUrl());
        assertNotNull(record.dim());
        assertEquals("dim", record.dim().getName());
    }

    @Test
    public void everySampleHasAGcoiAndAnIsbn() throws Exception {
        File[] files = SAMPLES.toFile().listFiles((dir, name) -> name.endsWith(".xml"));
        assertEquals(5, files.length);
        for (File file : files) {
            OnixRecord record = only(reader.read(file));
            assertEquals(file.getName(), record.gcoi() + ".xml");
            assertFalse(file.getName(), record.isbns().isEmpty());
        }
    }

    @Test
    public void unnamedContributorsAreFlagged() throws Exception {
        assertTrue(only(reader.read(SAMPLES.resolve("29303100808420.xml").toFile())).unnamedContributors());
    }

    @Test
    public void deletionNotificationIsRecognized() throws Exception {
        String onix = Files.readString(SAMPLES.resolve("29303100971260.xml"))
            .replace("<NotificationType>03</NotificationType>", "<NotificationType>05</NotificationType>");
        File deleted = temporaryFolder.newFile("29303100971260.xml");
        Files.writeString(deleted.toPath(), onix);

        assertTrue(only(reader.read(deleted)).isDeletion());
    }

    @Test
    public void malformedXmlIsRejected() throws Exception {
        File broken = temporaryFolder.newFile("broken.xml");
        Files.writeString(broken.toPath(), "<ONIXMessage><Product>");

        assertThrows(JDOMException.class, () -> reader.read(broken));
    }

    /** A daily delivery: two books, each as a print and an e-book product. */
    @Test
    public void everyProductOfADailyFileIsARecordOfItsOwn() throws Exception {
        File daily = SAMPLES.resolve("daily").resolve("20261008_I_PUL_ONIX.xml").toFile();

        List<OnixRecord> records = reader.read(daily);

        assertEquals(List.of("COM.ONIXSUITE.9782390612735", "COM.ONIXSUITE.9782390612742",
            "COM.ONIXSUITE.9782390617266", "COM.ONIXSUITE.9782390617273"),
            records.stream().map(OnixRecord::reference).toList());
        assertEquals(List.of("29303100999540", "29303100999540", "29303100852640", "29303100852640"),
            records.stream().map(OnixRecord::gcoi).toList());
        // each product carries its own ISBN, then the one of its other format: never those of the other book
        assertEquals(List.of("9782390612735", "9782390612742"), records.get(0).isbns());
        assertEquals(List.of("9782390612742", "9782390612735"), records.get(1).isbns());
        assertEquals(List.of("9782390617266", "9782390617273"), records.get(2).isbns());
        assertTrue(records.get(1).title().startsWith("Le Spirituel"));
        assertTrue(records.get(2).title().startsWith("La Mort, objet-limite"));
        for (OnixRecord record : records) {
            assertEquals(daily, record.file());
            Element message = record.onix().getRootElement();
            assertEquals("ONIXMessage", message.getName());
            assertEquals("3.0", message.getAttributeValue("release"));
            assertNotNull(message.getChild("Header"));
            assertEquals(1, message.getChildren("Product").size());
            assertEquals(record.reference(), message.getChild("Product").getChildText("RecordReference"));
            assertEquals(1, record.dim().getChildren().stream()
                .filter(field -> "title".equals(field.getAttributeValue("element"))).count());
        }
    }

    /**
     * A person listed twice in a product (one entry per role) is one author: the first entry, in SequenceNumber
     * order, is kept with its role and the whole author group of the other one is dropped.
     */
    @Test
    public void aContributorListedTwiceIsKeptOnceWithItsFirstRole() throws Exception {
        // contributor 5 (A14, author) becomes a second entry of contributor 1 (B01, editor), typed differently
        String onix = Files.readString(SAMPLES.resolve("29303100971260.xml"))
            .replace("<PersonNameInverted>Texte, Anna</PersonNameInverted>",
                "<PersonNameInverted>SAMET,  Dov</PersonNameInverted>");
        File twice = temporaryFolder.newFile("29303100971260.xml");
        Files.writeString(twice.toPath(), onix);

        Element dim = only(reader.read(twice)).dim();

        assertEquals(List.of("Samet, Dov", "Conducteur, Diego", "Groupe Bidon", "Inconnu, Zoé"),
            dimValues(dim, "dc", "contributor", "author"));
        assertEquals(List.of("scientific_director_editor", "collaborator", "scientific_director_editor",
            "#PLACEHOLDER_PARENT_METADATA_VALUE#"), dimValues(dim, "authors", "role", null));
        assertEquals(4, dimValues(dim, "authors", "email", null).size());
        assertEquals(4, dimValues(dim, "authors", "identifier", "orcid").size());
        assertEquals(4, dimValues(dim, "authors", "identifier", "fgs").size());
        assertEquals(4, dimValues(dim, "authors", "institution", "code").size());
    }

    @Test
    public void aMessageWithoutProductGivesNoRecord() throws Exception {
        File empty = temporaryFolder.newFile("empty.xml");
        Files.writeString(empty.toPath(), "<ONIXMessage release=\"3.0\"><Header/></ONIXMessage>");

        assertTrue(reader.read(empty).isEmpty());
    }

    private static List<String> dimValues(Element dim, String schema, String element, String qualifier) {
        return dim.getChildren().stream()
            .filter(field -> schema.equals(field.getAttributeValue("mdschema"))
                && element.equals(field.getAttributeValue("element"))
                && Objects.equals(qualifier, field.getAttributeValue("qualifier")))
            .map(Element::getTextTrim)
            .toList();
    }

    private static OnixRecord only(List<OnixRecord> records) {
        assertEquals(1, records.size());
        return records.get(0);
    }
}
