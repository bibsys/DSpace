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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

import org.dspace.AbstractIntegrationTestWithDatabase;
import org.dspace.authorize.ResourcePolicy;
import org.dspace.authorize.factory.AuthorizeServiceFactory;
import org.dspace.authorize.service.AuthorizeService;
import org.dspace.builder.CollectionBuilder;
import org.dspace.builder.CommunityBuilder;
import org.dspace.builder.GroupBuilder;
import org.dspace.builder.ItemBuilder;
import org.dspace.content.Bitstream;
import org.dspace.content.Bundle;
import org.dspace.content.Collection;
import org.dspace.content.Item;
import org.dspace.content.MetadataFieldName;
import org.dspace.content.MetadataValue;
import org.dspace.content.factory.ContentServiceFactory;
import org.dspace.content.service.BitstreamService;
import org.dspace.content.service.ItemService;
import org.dspace.core.Constants;
import org.dspace.discovery.IndexingService;
import org.dspace.discovery.indexobject.IndexableItem;
import org.dspace.services.factory.DSpaceServicesFactory;
import org.dspace.uclouvain.core.model.publication.Publication;
import org.dspace.uclouvain.factories.UCLouvainServiceFactory;
import org.dspace.uclouvain.pul.Outcome.Decision;
import org.jdom2.JDOMException;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * {@link PulImporter}: the sample ONIX files decided, created and updated against publications indexed in the
 * embedded Solr.
 */
public class PulImporterIT extends AbstractIntegrationTestWithDatabase {

    private static final Path SAMPLES = Path.of("src", "test", "data", "pul");
    private static final String EDITOR_ROLE = "scientific_director_editor";

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final IndexingService indexingService = DSpaceServicesFactory.getInstance().getServiceManager()
        .getServiceByName(IndexingService.class.getName(), IndexingService.class);

    private final ItemService itemService = ContentServiceFactory.getInstance().getItemService();
    private final AuthorizeService authorizeService = AuthorizeServiceFactory.getInstance().getAuthorizeService();

    private final BitstreamService bitstreamService = ContentServiceFactory.getInstance().getBitstreamService();

    /** Serves a 300x450 JPEG for any URL and records the URLs asked; can be told to fail. */
    private static class StubCoverFetcher extends CoverFetcher {
        final List<String> requested = new ArrayList<>();
        boolean failing;

        @Override
        public InputStream open(String url) throws IOException {
            requested.add(url);
            if (failing) {
                throw new IOException("no network in tests");
            }
            BufferedImage image = new BufferedImage(300, 450, BufferedImage.TYPE_INT_RGB);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(image, "jpg", bytes);
            return new ByteArrayInputStream(bytes.toByteArray());
        }
    }

    private final StubCoverFetcher coverFetcher = new StubCoverFetcher();
    private PulImporter importer;
    private Collection collection;
    private Item matchedByGcoi;
    private Item matchedByIsbn;
    private Item gcoiOfAmbiguous;
    private Item isbnOfAmbiguous;

    @Override
    @Before
    public void setUp() throws Exception {
        super.setUp();
        importer = new PulImporter(
            new OnixRecordReader(DSpaceServicesFactory.getInstance().getConfigurationService()),
            UCLouvainServiceFactory.getInstance().getPublicationService(),
            UpdatePolicy.fromConfiguration(DSpaceServicesFactory.getInstance().getConfigurationService()),
            coverFetcher);

        context.turnOffAuthorisationSystem();
        parentCommunity = CommunityBuilder.createCommunity(context).withName("Parent Community").build();
        collection = CollectionBuilder.createCollection(context, parentCommunity)
            .withName("Publications").withEntityType(Publication.ENTITY_TYPE).build();
        // sample 29303100021680: same GCOI
        matchedByGcoi = ItemBuilder.createItem(context, collection).withTitle("Mons")
            .withMetadata("dc", "identifier", "gcoi", "29303100021680").withdrawn().build();
        // sample 29303100123320: no GCOI anywhere, its e-book ISBN typed with hyphens
        matchedByIsbn = ItemBuilder.createItem(context, collection).withTitle("Apprentissage")
            .withMetadata("dc", "identifier", "isbn", "978-2-87558-410-6").build();
        // sample 29303100293170: GCOI on one item, ISBN on another
        gcoiOfAmbiguous = ItemBuilder.createItem(context, collection).withTitle("Crisis (GCOI)")
            .withMetadata("dc", "identifier", "gcoi", "29303100293170").build();
        isbnOfAmbiguous = ItemBuilder.createItem(context, collection).withTitle("Crisis (ISBN)")
            .withMetadata("dc", "identifier", "isbn", "9782875585264").build();
        for (Item item : List.of(matchedByGcoi, matchedByIsbn, gcoiOfAmbiguous, isbnOfAmbiguous)) {
            indexingService.indexContent(context, new IndexableItem(item), true);
        }
        indexingService.commit();
        // the authorization system stays off: the script runs as an administrator
    }

    @Test
    public void gcoiHitIsAnUpdateWhateverTheItemVisibility() throws Exception {
        Outcome outcome = decide(sample("29303100021680"));
        assertEquals(Decision.UPDATE, outcome.decision());
        assertEquals(matchedByGcoi, outcome.item());
        assertTrue(outcome.describe(), outcome.message().contains("GCOI 29303100021680"));
        assertTrue(outcome.describe(), outcome.describe().contains("[withdrawn]"));
    }

    @Test
    public void isbnHitOnTheOtherFormatIsAnUpdate() throws Exception {
        Outcome outcome = decide(sample("29303100123320"));
        assertEquals(Decision.UPDATE, outcome.decision());
        assertEquals(matchedByIsbn, outcome.item());
        assertTrue(outcome.describe(), outcome.message().startsWith("matched by ISBN"));
    }

    @Test
    public void gcoiAndIsbnOnDifferentItemsIsAmbiguous() throws Exception {
        Outcome outcome = decide(sample("29303100293170"));
        assertEquals(Decision.AMBIGUOUS, outcome.decision());
        assertNull(outcome.item());
        assertTrue(outcome.describe(), outcome.message().contains(gcoiOfAmbiguous.getID().toString()));
        assertTrue(outcome.describe(), outcome.message().contains(isbnOfAmbiguous.getID().toString()));
    }

    @Test
    public void noHitIsACreation() throws Exception {
        Outcome outcome = decide(sample("29303100808420"));
        assertEquals(Decision.CREATE, outcome.decision());
        assertNull(outcome.item());
        assertTrue(outcome.describe(), outcome.title().startsWith("La Pédagogie"));
    }

    @Test
    public void deletionNoticeIsOnlyReported() throws Exception {
        String onix = Files.readString(sample("29303100971260").toPath())
            .replace("<NotificationType>03</NotificationType>", "<NotificationType>05</NotificationType>");
        File deleted = temporaryFolder.newFile("29303100971260.xml");
        Files.writeString(deleted.toPath(), onix);

        Outcome outcome = decide(deleted);
        assertEquals(Decision.DELETED_NOTICE, outcome.decision());
        assertNull(outcome.item());
    }

    @Test
    public void unreadableFileIsAnError() throws Exception {
        File broken = temporaryFolder.newFile("broken.xml");
        Files.writeString(broken.toPath(), "not xml at all");

        assertThrows(JDOMException.class, () -> importer.read(broken));
        assertTrue(Outcome.unreadable(broken, "why").describe().startsWith("ERROR"));
    }

    @Test
    public void fileWithoutProductIsAnError() throws Exception {
        File empty = temporaryFolder.newFile("empty.xml");
        Files.writeString(empty.toPath(), "<ONIXMessage release=\"3.0\"><Header/></ONIXMessage>");

        assertThrows(IllegalArgumentException.class, () -> importer.read(empty));
    }

    @Test
    public void createsTheBookFromTheDimAndKeepsTheOnixAsAdminBitstream() throws Exception {
        Outcome decided = decide(sample("29303100808420"));
        assertEquals(Decision.CREATE, decided.decision());

        Outcome created = importer.create(context, decided, collection.getID());
        context.commit();

        Item item = created.item();
        assertNotNull(item);
        assertEquals(Decision.CREATE, created.decision());
        assertTrue(created.message(), created.message().contains("created " + item.getHandle()));
        assertTrue(item.isArchived());
        assertEquals(collection, item.getOwningCollection());
        assertEquals("La Pédagogie en questions : Guide de l'enseignant", value(item, "dc.title"));
        assertEquals("29303100808420", value(item, "dc.identifier.gcoi"));
        assertEquals(2, itemService.getMetadataByMetadataString(item, "dc.identifier.isbn").size());
        assertEquals("text::book", value(item, "dc.type.maintype"));
        assertEquals("PUL", value(item, "dcterms.source"));
        // no author in this record: the author group must be empty everywhere
        for (String field : List.of("dc.contributor.author", "authors.role", "authors.email",
                "authors.identifier.orcid", "authors.identifier.fgs", "authors.institution.code")) {
            assertEquals(field, List.of(), values(item, field));
        }
        // the ONIX descriptions were HTML
        String abstractText = value(item, "dc.description.abstract");
        assertFalse(abstractText, abstractText.contains("<"));
        assertTrue(abstractText, abstractText.startsWith("Ce guide vise"));

        List<Bundle> bundles = item.getBundles(Constants.METADATA_BUNDLE_NAME);
        assertEquals(1, bundles.size());
        Bitstream onix = bundles.get(0).getBitstreams().get(0);
        assertEquals("COM.ONIXSUITE.9782874630972.xml", onix.getName());
        assertEquals(PulImporter.ONIX_FORMAT, onix.getFormat(context).getShortDescription());
        assertTrue("admin only", authorizeService.getPolicies(context, onix).isEmpty());
        assertTrue("admin only", authorizeService.getPolicies(context, bundles.get(0)).isEmpty());
        assertTrue(item.getBundles("ORIGINAL").isEmpty());
    }

    @Test
    public void createdAuthorsCarryTheWholeCrisGroupWithPlaceholders() throws Exception {
        // sample 29303100971260: five contributors
        Item item = importer.create(context, decide(sample("29303100971260")),
            collection.getID()).item();
        context.commit();

        assertEquals(5, values(item, "dc.contributor.author").size());
        assertEquals(List.of(EDITOR_ROLE, "collaborator", EDITOR_ROLE, "#PLACEHOLDER_PARENT_METADATA_VALUE#",
            "author"), values(item, "authors.role"));
        for (String field : List.of("authors.email", "authors.identifier.orcid", "authors.identifier.fgs",
                "authors.institution.code")) {
            assertEquals(field, java.util.Collections.nCopies(5, "#PLACEHOLDER_PARENT_METADATA_VALUE#"),
                values(item, field));
        }
    }

    @Test
    public void aCreatedBookIsFoundByTheNextRun() throws Exception {
        Item item = importer.create(context, decide(sample("29303100808420")),
            collection.getID()).item();
        context.commit();
        indexingService.indexContent(context, new IndexableItem(item), true);
        indexingService.commit();

        Outcome again = decide(sample("29303100808420"));
        assertEquals(Decision.UPDATE, again.decision());
        assertEquals(item, again.item());
        assertTrue(again.message(), again.message().contains("GCOI 29303100808420"));
    }

    /**
     * The script commits after every file, which closes the Hibernate session: a {@link Collection} kept from one
     * file to the next is unusable (production: "could not initialize proxy ... no Session" on every creation,
     * through the template item of the collection). Hence the collection id, loaded again by each creation.
     */
    @Test
    public void createsAfterACommitInACollectionWithATemplateItem() throws Exception {
        itemService.createTemplateItem(context, collection);
        context.commit();

        Outcome created = importer.create(context, decide(sample("29303100808420")),
            collection.getID());
        context.commit();

        assertEquals(Decision.CREATE, created.decision());
        assertEquals(collection.getID(), created.item().getOwningCollection().getID());
    }

    @Test
    public void aCreatedBookIsFoundRightAfterItsCommitWithoutManualIndexing() throws Exception {
        Item item = importer.create(context, decide(sample("29303100808420")),
            collection.getID()).item();
        context.commit();

        Outcome again = decide(sample("29303100808420"));
        assertEquals(again.describe(), Decision.UPDATE, again.decision());
        assertEquals(item.getID(), again.item().getID());
    }

    // DAILY FILES =====================================================================================================

    /** What the script does with a file: its products in order, one transaction each. */
    private List<Outcome> importFile(File file) throws Exception {
        List<Outcome> outcomes = new ArrayList<>();
        for (OnixRecord record : importer.read(file)) {
            Outcome decided = importer.decide(context, record);
            outcomes.add(decided.decision() == Decision.CREATE
                ? importer.create(context, decided, collection.getID())
                : importer.update(context, decided));
            context.commit();
        }
        return outcomes;
    }

    /**
     * A daily delivery holds several books, each as a print and an e-book product (here 2 books, 4 products). In
     * production the whole file was read as one record: a single notice got the titles, ISBNs, GCOIs, subjects and
     * authors of every book of the file.
     */
    @Test
    public void dailyFileGivesOnePublicationPerBookCompletedByItsEbookProduct() throws Exception {
        List<Outcome> outcomes = importFile(SAMPLES.resolve("daily").resolve("20261008_I_PUL_ONIX.xml").toFile());

        assertEquals(List.of(Decision.CREATE, Decision.UPDATE, Decision.CREATE, Decision.UPDATE),
            outcomes.stream().map(Outcome::decision).toList());
        assertEquals(outcomes.get(0).item().getID(), outcomes.get(1).item().getID());
        assertEquals(outcomes.get(2).item().getID(), outcomes.get(3).item().getID());
        assertFalse(outcomes.get(0).item().getID().equals(outcomes.get(2).item().getID()));

        Item spirituel = itemService.find(context, outcomes.get(1).item().getID());
        assertEquals(List.of("Le Spirituel : Un concept opératoire en sciences humaines et sociales"),
            values(spirituel, "dc.title"));
        assertEquals(List.of("29303100999540"), values(spirituel, "dc.identifier.gcoi"));
        assertEquals(List.of("9782390612735", "9782390612742"), values(spirituel, "dc.identifier.isbn"));
        assertEquals(List.of("published"), values(spirituel, "publication.publicationStatus"));
        assertEquals(1, values(spirituel, "dc.description.abstract").size());
        assertEquals(List.of("Watthee-Delmotte, Myriam", "Le Fustec, Claude", "Vinson, Éric",
            "Gravend-Tirole, Xavier"), values(spirituel, "dc.contributor.author"));
        assertEquals(List.of("Philosophie, lettres, linguistique et histoire", "Religion et morale", "Sociologie"),
            values(spirituel, "dc.subject"));
        // only the e-book product carries the license
        assertEquals(List.of("https://creativecommons.org/licenses/by-nc-nd/3.0/"),
            values(spirituel, "dcterms.license"));
        // the ONIX of each product, alone, not the delivered file
        List<Bitstream> onix = spirituel.getBundles(Constants.METADATA_BUNDLE_NAME).get(0).getBitstreams();
        assertEquals(List.of("COM.ONIXSUITE.9782390612735.xml", "COM.ONIXSUITE.9782390612742.xml"),
            onix.stream().map(Bitstream::getName).sorted().toList());
        for (Bitstream bitstream : onix) {
            String content = new String(bitstreamService.retrieve(context, bitstream).readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(bitstream.getName(), 2, content.split("<Product>", -1).length);
            assertFalse(bitstream.getName(), content.contains("La Mort, objet-limite"));
            assertEquals("20261008_I_PUL_ONIX.xml", bitstream.getSource());
        }

        Item mort = itemService.find(context, outcomes.get(3).item().getID());
        assertEquals(List.of("La Mort, objet-limite : Au bord de l'inconnaissance"), values(mort, "dc.title"));
        assertEquals(List.of("29303100852640"), values(mort, "dc.identifier.gcoi"));
        assertEquals(List.of("9782390617266", "9782390617273"), values(mort, "dc.identifier.isbn"));
        assertEquals(List.of("Geus, Christophe", "Rezsohazy, René", "Servais, Olivier"),
            values(mort, "dc.contributor.author"));
        assertEquals(List.of(), values(mort, "dcterms.license"));
    }

    @Test
    public void replayingADailyFileChangesNothing() throws Exception {
        File daily = SAMPLES.resolve("daily").resolve("20261008_I_PUL_ONIX.xml").toFile();
        importFile(daily);

        List<Outcome> again = importFile(daily);

        for (Outcome outcome : again) {
            assertEquals(outcome.describe(), Decision.UPDATE, outcome.decision());
            assertTrue(outcome.describe(), outcome.message().contains("no metadata change"));
        }
    }

    // UPDATE ==========================================================================================================

    /**
     * A hand-made notice of sample 29303100971260 (TARK proceedings), with an ISBN no fixture of {@link #setUp}
     * carries: what the update lists let the ONIX change.
     */
    private Item existingTark(Item authorProfile) {
        return ItemBuilder.createItem(context, collection)
            .withTitle("Old title")
            .withMetadata("dc", "description", "abstract", "Old abstract")
            .withMetadata("dc", "identifier", "isbn", "978-2-87463-077-4")
            .withMetadata("dc", "subject", null, "Existing subject")
            .withMetadata("dc", "date", "issued", "2015-01-01")
            .withMetadata("dc", "type", "subtype", "conference-proceedings")
            .withMetadata("dc", "contributor", "etal", "true")
            .withAuthor("Samet, Dov", authorProfile.getID().toString())
            .withMetadata("authors", "role", null, "author")
            .build();
    }

    @Test
    public void updateFollowsTheThreeListsAndLeavesTheRestAlone() throws Exception {
        Collection persons = CollectionBuilder.createCollection(context, parentCommunity)
            .withName("Persons").withEntityType("Person").build();
        Item profile = ItemBuilder.createItem(context, persons).withTitle("Samet, Dov").build();
        Item existing = existingTark(profile);
        indexingService.indexContent(context, new IndexableItem(existing), true);
        indexingService.commit();

        Outcome decided = decide(sample("29303100971260"));
        assertEquals(Decision.UPDATE, decided.decision());
        assertEquals(existing, decided.item());
        Outcome updated = importer.update(context, decided);
        context.commit();

        Item item = updated.item();
        // replace
        assertTrue(value(item, "dc.title").startsWith("Theoretical Aspects of Rationality and Knowledge"));
        assertEquals(2, values(item, "dc.description.abstract").size());
        assertTrue(value(item, "dc.description.abstract").startsWith("The biannual conferences"));
        // merge: the ONIX ISBN is the existing one typed with hyphens, nothing is added twice
        assertEquals(List.of("978-2-87463-077-4"), values(item, "dc.identifier.isbn"));
        assertEquals(List.of("29303100971260"), values(item, "dc.identifier.gcoi"));
        assertEquals(List.of("Existing subject", "Psychologie et éducation"), values(item, "dc.subject"));
        assertEquals(List.of("PUL"), values(item, "dcterms.source"));
        // add-if-empty
        assertEquals("2015-01-01", value(item, "dc.date.issued"));
        assertEquals("Presses universitaires de Louvain", value(item, "publication.editor.name"));
        assertEquals("300", value(item, "publication.numberOfPages"));
        assertEquals("eng", value(item, "dc.language.iso"));
        // never touched
        assertEquals("conference-proceedings", value(item, "dc.type.subtype"));
        // authors: Samet is already there, linked to its authority, and keeps its role; the others are appended
        assertEquals(List.of("Samet, Dov", "Conducteur, Diego", "Groupe Bidon", "Inconnu, Zoé", "Texte, Anna"),
            values(item, "dc.contributor.author"));
        assertEquals(profile.getID().toString(),
            itemService.getMetadataByMetadataString(item, "dc.contributor.author").get(0).getAuthority());
        assertEquals(List.of("author", "collaborator", "scientific_director_editor",
            "#PLACEHOLDER_PARENT_METADATA_VALUE#", "author"), values(item, "authors.role"));
        assertEquals("#PLACEHOLDER_PARENT_METADATA_VALUE#", itemService.getMetadata(item, "authors.email", 2));
        // et al. is dropped, the ONIX names its contributors
        assertEquals(List.of(), values(item, "dc.contributor.etal"));
        assertTrue(updated.message(), updated.message().contains("dc.contributor.etal removed"));
        assertEquals(1, item.getBundles(Constants.METADATA_BUNDLE_NAME).get(0).getBitstreams().size());
    }

    @Test
    public void replayingTheSameFileChangesNothing() throws Exception {
        Collection persons = CollectionBuilder.createCollection(context, parentCommunity)
            .withName("Persons").withEntityType("Person").build();
        Item existing = existingTark(ItemBuilder.createItem(context, persons).withTitle("Samet, Dov").build());
        indexingService.indexContent(context, new IndexableItem(existing), true);
        indexingService.commit();
        Item item = importer.update(context, decide(sample("29303100971260"))).item();
        context.commit();
        int metadataCount = item.getMetadata().size();

        Outcome again = importer.update(context, decide(sample("29303100971260")));
        context.commit();

        assertEquals(item, again.item());
        assertTrue(again.message(), again.message().contains("no metadata change"));
        assertEquals(metadataCount, item.getMetadata().size());
        assertEquals(1, item.getBundles(Constants.METADATA_BUNDLE_NAME).get(0).getBitstreams().size());
    }

    /**
     * An ONIX contributor is already an author when its name is one of the names of the profile an existing
     * author is linked to: the title of the profile, its official name or one of its name variants.
     */
    @Test
    public void contributorKnownUnderAnotherNameOfALinkedProfileIsNotAppended() throws Exception {
        Collection persons = CollectionBuilder.createCollection(context, parentCommunity)
            .withName("Persons").withEntityType("Person").build();
        // the ONIX of sample 29303100971260 names "Samet, Dov", "Texte, Anna" and "Inconnu, Zoé"
        Item byTitle = ItemBuilder.createItem(context, persons).withTitle("Samet, Dov").build();
        Item byOfficialName = ItemBuilder.createItem(context, persons).withTitle("Texte, Annabelle")
            .withMetadata("crisrp", "name", null, "Texte, Anna").build();
        Item byVariant = ItemBuilder.createItem(context, persons).withTitle("Inconnu, Zoé-Marie")
            .withMetadata("crisrp", "name", "variant", "Inconnu, Z.")
            .withMetadata("crisrp", "name", "variant", "INCONNU,  Zoé").build();
        Item existing = ItemBuilder.createItem(context, collection).withTitle("Linked authors")
            .withMetadata("dc", "identifier", "isbn", "978-2-87463-077-4")
            .withAuthor("Samet, D.", byTitle.getID().toString())
            .withAuthor("Texte, Annabelle", byOfficialName.getID().toString())
            .withAuthor("Inconnu, Zoé-Marie", byVariant.getID().toString())
            .build();
        indexingService.indexContent(context, new IndexableItem(existing), true);
        indexingService.commit();

        Outcome updated = importer.update(context, decide(sample("29303100971260")));
        context.commit();

        assertEquals(existing, updated.item());
        assertEquals(List.of("Samet, D.", "Texte, Annabelle", "Inconnu, Zoé-Marie", "Conducteur, Diego",
            "Groupe Bidon"), values(updated.item(), "dc.contributor.author"));
        assertTrue(updated.message(), updated.message().contains("dc.contributor.author +2"));
    }

    /** New authors go after the last existing one, also when the existing authors hold the same name twice. */
    @Test
    public void contributorsAreAppendedAfterExistingAuthorsHoldingTheSameNameTwice() throws Exception {
        Item existing = ItemBuilder.createItem(context, collection).withTitle("Same author twice")
            .withMetadata("dc", "identifier", "isbn", "978-2-87463-077-4")
            .withAuthor("Doublon, Jean")
            .withAuthor("Doublon, Jean")
            .withAuthor("Samet, Dov")
            .build();
        indexingService.indexContent(context, new IndexableItem(existing), true);
        indexingService.commit();

        Item item = importer.update(context, decide(sample("29303100971260"))).item();
        context.commit();

        assertEquals(List.of("Doublon, Jean", "Doublon, Jean", "Samet, Dov", "Conducteur, Diego", "Groupe Bidon",
            "Inconnu, Zoé", "Texte, Anna"), values(item, "dc.contributor.author"));
        assertEquals("collaborator", itemService.getMetadata(item, "authors.role", 3));
        assertEquals("author", itemService.getMetadata(item, "authors.role", 6));
    }

    @Test
    public void contributorsOfAnAuthorlessNoticeAreAllAppended() throws Exception {
        // the withdrawn fixture matched by GCOI has no author; the ONIX has four editors and a preface writer
        Outcome decided = decide(sample("29303100021680"));
        assertEquals(matchedByGcoi, decided.item());

        Item item = importer.update(context, decided).item();
        context.commit();

        assertEquals(List.of("Dumont, Amandine", "Thiry, Amandine", "Rousseaux, Xavier", "Campion, Jonas",
            "Préfacier, Paul"), values(item, "dc.contributor.author"));
        assertEquals(List.of("scientific_director_editor", "scientific_director_editor", "scientific_director_editor",
            "scientific_director_editor", "preface_writer"), values(item, "authors.role"));
        assertEquals("#PLACEHOLDER_PARENT_METADATA_VALUE#", itemService.getMetadata(item, "authors.email", 4));
    }

    @Test
    public void updateCompletesIncompleteAuthorGroupsWithoutTouchingExistingValues() throws Exception {
        // sample 29303100808420 names no contributor: only the repair of the existing group can change the authors
        Item existing = ItemBuilder.createItem(context, collection).withTitle("Incomplete groups")
            .withMetadata("dc", "identifier", "isbn", "9782874630972")
            .withAuthor("Full, Author")
            .withMetadata("authors", "role", null, "scientific_director_editor")
            .withMetadata("authors", "email", null, "full@example.org")
            .withMetadata("authors", "identifier", "orcid", "0000-0001-0000-0001")
            .withMetadata("authors", "identifier", "fgs", "12345")
            .withMetadata("authors", "institution", "code", "UCL")
            .withAuthor("Bare, Author")
            .build();
        indexingService.indexContent(context, new IndexableItem(existing), true);
        indexingService.commit();

        Outcome updated = importer.update(context, decide(sample("29303100808420")));
        context.commit();
        Item item = updated.item();

        assertTrue(updated.message(), updated.message().contains("author group completed (5 placeholder(s))"));
        assertEquals(List.of("Full, Author", "Bare, Author"), values(item, "dc.contributor.author"));
        // the complete author keeps every value
        assertEquals("full@example.org", itemService.getMetadata(item, "authors.email", 0));
        assertEquals("0000-0001-0000-0001", itemService.getMetadata(item, "authors.identifier.orcid", 0));
        assertEquals("12345", itemService.getMetadata(item, "authors.identifier.fgs", 0));
        assertEquals("UCL", itemService.getMetadata(item, "authors.institution.code", 0));
        assertEquals("scientific_director_editor", itemService.getMetadata(item, "authors.role", 0));
        // the bare author gets the placeholder everywhere (the default-role consumer may turn the role into author)
        for (String field : List.of("authors.email", "authors.identifier.orcid", "authors.identifier.fgs",
                "authors.institution.code")) {
            assertEquals(field, "#PLACEHOLDER_PARENT_METADATA_VALUE#", itemService.getMetadata(item, field, 1));
        }
        assertNotNull(itemService.getMetadata(item, "authors.role", 1));

        Outcome again = importer.update(context, decide(sample("29303100808420")));
        context.commit();
        assertFalse(again.message(), again.message().contains("author group completed"));
    }

    @Test
    public void etAlIsKeptWhenTheOnixItselfHasUnnamedContributors() throws Exception {
        // sample 29303100808420: one UnnamedPersons contributor, nothing named
        Item existing = ItemBuilder.createItem(context, collection).withTitle("Pédagogie")
            .withMetadata("dc", "identifier", "isbn", "9782874630972")
            .withMetadata("dc", "contributor", "etal", "true").build();
        indexingService.indexContent(context, new IndexableItem(existing), true);
        indexingService.commit();

        Item item = importer.update(context, decide(sample("29303100808420"))).item();
        context.commit();

        assertEquals(existing, item);
        assertEquals(List.of("true"), values(item, "dc.contributor.etal"));
        assertEquals(List.of(), values(item, "dc.contributor.author"));
    }

    // COVER ===========================================================================================================

    @Test
    public void coverIsDownloadedScaledAndKeptAsThumbnail() throws Exception {
        Outcome created = importer.create(context, decide(sample("29303100808420")),
            collection.getID());
        context.commit();
        Item item = created.item();

        assertTrue(created.message(), created.message().endsWith("cover stored"));
        assertEquals(1, coverFetcher.requested.size());
        assertTrue(coverFetcher.requested.get(0), coverFetcher.requested.get(0).contains("/THUMBNAIL/"));
        List<Bundle> thumbnails = item.getBundles(PulImporter.THUMBNAIL_BUNDLE);
        assertEquals(1, thumbnails.size());
        assertEquals(1, thumbnails.get(0).getBitstreams().size());
        Bitstream cover = thumbnails.get(0).getBitstreams().get(0);
        assertEquals("29303100808420.pdf.jpg", cover.getName());
        assertEquals(PulImporter.COVER_DESCRIPTION, cover.getDescription());
        assertEquals(coverFetcher.requested.get(0), cover.getSource());
        assertEquals("JPEG", cover.getFormat(context).getShortDescription());
        BufferedImage stored = ImageIO.read(bitstreamService.retrieve(context, cover));
        assertTrue("scaled to " + stored.getWidth() + "x" + stored.getHeight(),
            stored.getWidth() <= 175 && stored.getHeight() <= 175);
        // the thumbnail DSpace shows for the item is this cover
        assertEquals(cover, itemService.getThumbnail(context, item, false).getThumb());
    }

    @Test
    public void unchangedCoverUrlIsNotDownloadedAgain() throws Exception {
        Item item = importer.create(context, decide(sample("29303100808420")),
            collection.getID()).item();
        context.commit();
        indexingService.indexContent(context, new IndexableItem(item), true);
        indexingService.commit();

        Outcome again = importer.update(context, decide(sample("29303100808420")));
        context.commit();

        assertTrue(again.message(), again.message().endsWith("cover unchanged"));
        assertEquals(1, coverFetcher.requested.size());
        assertEquals(1, item.getBundles(PulImporter.THUMBNAIL_BUNDLE).get(0).getBitstreams().size());
    }

    @Test
    public void coverDownloadFailureDoesNotFailTheRecord() throws Exception {
        coverFetcher.failing = true;
        Outcome created = importer.create(context, decide(sample("29303100808420")),
            collection.getID());
        context.commit();

        assertEquals(Decision.CREATE, created.decision());
        assertTrue(created.item().isArchived());
        assertTrue(created.message(), created.message().contains("cover not stored: no network in tests"));
        assertTrue("no empty THUMBNAIL bundle left behind",
            created.item().getBundles(PulImporter.THUMBNAIL_BUNDLE).isEmpty());
    }

    // ATTACHED FILES ==================================================================================================

    private File pdfNamed(String name) throws IOException {
        File pdf = temporaryFolder.newFile(name);
        Files.writeString(pdf.toPath(), "%PDF-1.4\n%fake content for tests\n%%EOF\n");
        return pdf;
    }

    private File epubNamed(String name) throws IOException {
        File epub = temporaryFolder.newFile(name);
        Files.writeString(epub.toPath(), "PK fake epub content for tests");
        return epub;
    }

    private Item indexedBook(String gcoi, String license) throws Exception {
        ItemBuilder builder = ItemBuilder.createItem(context, collection).withTitle("Book " + gcoi)
            .withMetadata("dc", "identifier", "gcoi", gcoi);
        if (license != null) {
            builder.withMetadata("dcterms", "license", null, license);
        }
        Item item = builder.build();
        indexingService.indexContent(context, new IndexableItem(item), true);
        indexingService.commit();
        return item;
    }

    @Test
    public void pdfWithoutPublicationYetIsPendingAndBadNamesAreErrors() throws Exception {
        Outcome pending = importer.decideFile(context, pdfNamed("29303100999999.pdf"));
        assertEquals(Decision.PENDING, pending.decision());
        assertTrue(pending.describe(), pending.message().contains("GCOI 29303100999999"));
        assertTrue(pending.describe(), pending.message().contains("left for a later run"));

        Outcome pendingIsbn = importer.decideFile(context, pdfNamed("978-2-39061-999-9.pdf"));
        assertEquals(Decision.PENDING, pendingIsbn.decision());
        assertTrue(pendingIsbn.describe(), pendingIsbn.message().contains("ISBN 978-2-39061-999-9"));

        Outcome error = importer.decideFile(context, pdfNamed("cover-letter.pdf"));
        assertEquals(Decision.ERROR, error.decision());
        assertEquals(Decision.ERROR, importer.decideFile(context, pdfNamed("12345.pdf")).decision());
        Outcome invalid = importer.decideFile(context, epubNamed("29303100999999.epub.invalid"));
        assertEquals(Decision.ERROR, invalid.decision());
        assertEquals("not a .epub or .pdf file", invalid.message());
    }

    @Test
    public void epubIsStoredNextToThePdfUnderTheGcoiWithoutPrimaryBitstream() throws Exception {
        GroupBuilder.createGroup(context).withName("UCLouvain network").build();
        Item book = indexedBook("29303100000004", null);

        importer.storeFile(context, importer.decideFile(context, pdfNamed("29303100000004.pdf")));
        context.commit();
        Outcome decided = importer.decideFile(context, epubNamed("29303100000004.EPUB"));
        assertEquals(Decision.UPDATE, decided.decision());
        assertTrue(decided.describe(), decided.message().startsWith("EPUB for GCOI 29303100000004"));
        assertTrue(decided.describe(), decided.message().endsWith("stored as 29303100000004.epub"));
        Outcome stored = importer.storeFile(context, decided);
        context.commit();

        assertEquals(book.getID(), stored.item().getID());
        assertTrue(stored.message(), stored.message().endsWith("stored 29303100000004.epub (restricted)"));
        Bundle original = stored.item().getBundles(Constants.CONTENT_BUNDLE_NAME).get(0);
        assertEquals(List.of("29303100000004.pdf", "29303100000004.epub"),
            original.getBitstreams().stream().map(Bitstream::getName).toList());
        Bitstream epub = original.getBitstreams().get(1);
        assertEquals("29303100000004.EPUB", epub.getSource());
        assertEquals("EPUB", epub.getFormat(context).getShortDescription());
        assertNull(original.getPrimaryBitstream());
        List<ResourcePolicy> policies = authorizeService.getPolicies(context, epub);
        assertEquals(policies.toString(), 1, policies.size());
        assertEquals("restricted", policies.get(0).getRpName());
    }

    @Test
    public void pdfNamedAfterTheIsbnIsStoredUnderTheGcoi() throws Exception {
        Item book = ItemBuilder.createItem(context, collection).withTitle("Book with both identifiers")
            .withMetadata("dc", "identifier", "gcoi", "29303100000003")
            .withMetadata("dc", "identifier", "isbn", "978-2-87558-999-0").build();
        indexingService.indexContent(context, new IndexableItem(book), true);
        indexingService.commit();
        GroupBuilder.createGroup(context).withName("UCLouvain network").build();

        Outcome decided = importer.decideFile(context, pdfNamed("9782875589990.pdf"));
        assertEquals(Decision.UPDATE, decided.decision());
        assertEquals(book, decided.item());
        assertTrue(decided.describe(), decided.message().contains("ISBN 9782875589990"));
        assertTrue(decided.describe(), decided.message().endsWith("stored as 29303100000003.pdf"));
        Outcome stored = importer.storeFile(context, decided);
        context.commit();

        Bundle original = stored.item().getBundles(Constants.CONTENT_BUNDLE_NAME).get(0);
        assertEquals(1, original.getBitstreams().size());
        assertEquals("29303100000003.pdf", original.getBitstreams().get(0).getName());
        assertEquals("9782875589990.pdf", original.getBitstreams().get(0).getSource());

        // the same book delivered again under its GCOI replaces that very file
        Outcome again = importer.storeFile(context, importer.decideFile(context, pdfNamed("29303100000003.pdf")));
        context.commit();
        assertTrue(again.message(), again.message().endsWith("replaced 29303100000003.pdf (restricted)"));
        assertEquals(1, again.item().getBundles(Constants.CONTENT_BUNDLE_NAME).get(0).getBitstreams().size());
    }

    @Test
    public void pdfOfABookWithoutGcoiKeepsItsDeliveredName() throws Exception {
        Item book = ItemBuilder.createItem(context, collection).withTitle("Hand-made notice, ISBN only")
            .withMetadata("dc", "identifier", "isbn", "9782875589620").build();
        indexingService.indexContent(context, new IndexableItem(book), true);
        indexingService.commit();
        GroupBuilder.createGroup(context).withName("UCLouvain network").build();

        Outcome stored = importer.storeFile(context, importer.decideFile(context, pdfNamed("9782875589620.pdf")));
        context.commit();

        assertEquals("9782875589620.pdf",
            stored.item().getBundles(Constants.CONTENT_BUNDLE_NAME).get(0).getBitstreams().get(0).getName());
    }

    @Test
    public void pdfOfALicensedBookIsOpenAccess() throws Exception {
        Item book = indexedBook("29303100000001", "https://creativecommons.org/licenses/by-nc-nd/3.0/");

        Outcome decided = importer.decideFile(context, pdfNamed("29303100000001.pdf"));
        assertEquals(Decision.UPDATE, decided.decision());
        assertEquals(book, decided.item());
        Outcome stored = importer.storeFile(context, decided);
        context.commit();

        assertTrue(stored.message(), stored.message().endsWith("stored 29303100000001.pdf (openaccess)"));
        Bundle original = stored.item().getBundles(Constants.CONTENT_BUNDLE_NAME).get(0);
        assertEquals(1, original.getBitstreams().size());
        Bitstream pdf = original.getBitstreams().get(0);
        assertEquals("29303100000001.pdf", pdf.getName());
        assertNull(original.getPrimaryBitstream());
        assertEquals("Adobe PDF", pdf.getFormat(context).getShortDescription());
        assertEquals("https://creativecommons.org/licenses/by-nc-nd/3.0/",
            bitstreamService.getMetadataFirstValue(pdf, new MetadataFieldName("dc.rights.license"), null));
        List<ResourcePolicy> policies = authorizeService.getPolicies(context, pdf);
        assertEquals(policies.toString(), 1, policies.size());
        assertEquals("Anonymous", policies.get(0).getGroup().getName());
        assertEquals(Constants.READ, policies.get(0).getAction());
        assertEquals("openaccess", policies.get(0).getRpName());
    }

    @Test
    public void pdfOfAnUnlicensedBookIsRestrictedAndReplacesTheSameName() throws Exception {
        GroupBuilder.createGroup(context).withName("UCLouvain network").build();
        Item book = indexedBook("29303100000002", null);

        importer.storeFile(context, importer.decideFile(context, pdfNamed("29303100000002.pdf")));
        context.commit();
        File newer = temporaryFolder.newFolder("newer").toPath().resolve("29303100000002.pdf").toFile();
        Files.writeString(newer.toPath(), "%PDF-1.4\n%second delivery\n%%EOF\n");
        Outcome again = importer.storeFile(context, importer.decideFile(context, newer));
        context.commit();

        assertTrue(again.message(), again.message().endsWith("replaced 29303100000002.pdf (restricted)"));
        // read the item the import worked on: `book` is stale after the commits (entities are detached on commit)
        assertEquals(book.getID(), again.item().getID());
        Bundle original = again.item().getBundles(Constants.CONTENT_BUNDLE_NAME).get(0);
        assertEquals(1, original.getBitstreams().size());
        Bitstream pdf = original.getBitstreams().get(0);
        assertNull(original.getPrimaryBitstream());
        assertNull(bitstreamService.getMetadataFirstValue(pdf, new MetadataFieldName("dc.rights.license"), null));
        List<ResourcePolicy> policies = authorizeService.getPolicies(context, pdf);
        assertEquals(policies.toString(), 1, policies.size());
        assertEquals("UCLouvain network", policies.get(0).getGroup().getName());
        assertEquals("restricted", policies.get(0).getRpName());
    }

    private List<String> values(Item item, String field) {
        return itemService.getMetadataByMetadataString(item, field).stream().map(MetadataValue::getValue).toList();
    }

    private String value(Item item, String field) {
        return itemService.getMetadataByMetadataString(item, field).stream().findFirst()
            .map(MetadataValue::getValue).orElse(null);
    }

    /** The decision for a file holding a single product. */
    private Outcome decide(File file) throws Exception {
        List<OnixRecord> records = importer.read(file);
        assertEquals(1, records.size());
        return importer.decide(context, records.get(0));
    }

    private static File sample(String gcoi) {
        return SAMPLES.resolve(gcoi + ".xml").toFile();
    }
}
