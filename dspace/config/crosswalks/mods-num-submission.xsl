<?xml version="1.0" encoding="utf-8"?>
<xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                xmlns:dim="http://www.dspace.org/xmlns/dspace/dim"
                xmlns:mods="http://www.loc.gov/mods/v3" version="1.0">
    <xsl:output indent="yes" method="xml"/>

    <xsl:variable name="PLACEHOLDER">#PLACEHOLDER_PARENT_METADATA_VALUE#</xsl:variable>
    <xsl:template match="text()">
    </xsl:template>

    <!-- FUNCTIONS ==================================================== -->
    <!-- Write the `lang` attribute of the current `dim:field`, from the language of a MODS element: its own     -->
    <!-- `lang` / `xml:lang` attribute, or the one of its nearest ancestor (`titleInfo/@xml:lang` for a title,  -->
    <!-- `subject/@lang` for a topic, ...). ISO 639-2 codes are converted to ISO 639-1, as expected by DSpace;  -->
    <!-- an already two letters code is kept; any other value gives no `lang` attribute.                        -->
    <!--   * node: the MODS element holding the value (default: the current node)                               -->
    <xsl:template name="lang">
        <xsl:param name="node" select="."/>
        <!-- `ancestor-or-self` is a reverse axis, but a parenthesized node-set is in document order: `last()` is  -->
        <!-- the nearest element having a language                                                               -->
        <xsl:variable name="element" select="($node/ancestor-or-self::*[@lang or @xml:lang])[last()]"/>
        <xsl:variable name="code">
            <xsl:choose>
                <xsl:when test="$element/@xml:lang">
                    <xsl:value-of select="normalize-space($element/@xml:lang)"/>
                </xsl:when>
                <xsl:otherwise>
                    <xsl:value-of select="normalize-space($element/@lang)"/>
                </xsl:otherwise>
            </xsl:choose>
        </xsl:variable>
        <xsl:variable name="translated">
            <xsl:choose>
                <xsl:when test="$code='fre' or $code='fra'">fr</xsl:when>
                <xsl:when test="$code='eng'">en</xsl:when>
                <xsl:when test="$code='dut' or $code='nld'">nl</xsl:when>
                <xsl:when test="$code='ger' or $code='deu'">de</xsl:when>
                <xsl:when test="$code='spa'">es</xsl:when>
                <xsl:when test="$code='ita'">it</xsl:when>
                <xsl:when test="$code='gre' or $code='ell'">el</xsl:when>
                <xsl:when test="$code='lat'">la</xsl:when>
                <xsl:when test="$code='jpn'">ja</xsl:when>
                <xsl:when test="string-length($code)=2">
                    <xsl:value-of select="$code"/>
                </xsl:when>
            </xsl:choose>
        </xsl:variable>
        <xsl:if test="$translated!=''">
            <xsl:attribute name="lang">
                <xsl:value-of select="$translated"/>
            </xsl:attribute>
        </xsl:if>
    </xsl:template>
    <xsl:template name="valueOrDefault">
        <xsl:param name="value"/>
        <xsl:param name="defaultValue">
            <xsl:value-of select="$PLACEHOLDER"/>
        </xsl:param>
        <xsl:choose>
            <xsl:when test="$value">
                <xsl:value-of select="normalize-space($value)"/>
            </xsl:when>
            <xsl:otherwise>
                <xsl:value-of select="$defaultValue"/>
            </xsl:otherwise>
        </xsl:choose>
    </xsl:template>

    <!-- ROOT ========================================================= -->
    <xsl:template match="//mods:mods">
        <xsl:element name="dim:dim">
            <xsl:apply-templates/>
        </xsl:element>
    </xsl:template>

    <!-- GENRE -> dc.type ============================================= -->
    <!--   AAT genres are plural (`books`, `manuscripts`): both forms are accepted -->
    <xsl:template match="/mods:mods/mods:genre">
        <xsl:variable name="genre" select="normalize-space(.)"/>
        <xsl:variable name="value">
            <xsl:choose>
                <xsl:when test="$genre='books' or $genre='book'">text::book</xsl:when>
                <xsl:when test="$genre='manuscripts' or $genre='manuscript'">text::manuscript</xsl:when>
                <xsl:otherwise><xsl:value-of select="$genre"/></xsl:otherwise>
            </xsl:choose>
        </xsl:variable>
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">type</xsl:attribute>
            <xsl:value-of select="normalize-space($value)"/>
        </xsl:element>
    </xsl:template>
    <!-- TITLE -> dc.title ============================================ -->
    <xsl:template match="/mods:mods/mods:titleInfo/mods:title">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">title</xsl:attribute>
            <xsl:call-template name="lang"/>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- ALTERNATIVE TITLE -> dc.title.alternative ============================================ -->
    <!-- `priority`: this pattern also matches the TITLE template, the most specific one must win -->
    <xsl:template match="/mods:mods/mods:titleInfo[@type='alternative' or @type='translated']/mods:title" priority="1">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">title</xsl:attribute>
            <xsl:attribute name="qualifier">alternative</xsl:attribute>
            <xsl:call-template name="lang"/>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- SUBTITLE -> dc.subtitle ============================================ -->
    <xsl:template match="/mods:mods/mods:titleInfo/mods:subTitle">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">subtitle</xsl:attribute>
            <xsl:call-template name="lang"/>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- ALTERNATIVE SUBTITLE -> dc.subtitle.alternative ============================================ -->
    <!-- `priority`: this pattern also matches the SUBTITLE template, the most specific one must win -->
    <xsl:template match="/mods:mods/mods:titleInfo[@type='alternative']/mods:subTitle" priority="1">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">subtitle</xsl:attribute>
            <xsl:attribute name="qualifier">alternative</xsl:attribute>
            <xsl:call-template name="lang"/>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- ABSTRACT -> dc.description.abstract ========================== -->
    <xsl:template match="/mods:mods/mods:abstract">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">description</xsl:attribute>
            <xsl:attribute name="qualifier">abstract</xsl:attribute>
            <xsl:call-template name="lang"/>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- LANGUAGE -> dc.language.iso -->
    <xsl:template match="/mods:mods/mods:language/mods:languageTerm[@type='code']">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">language</xsl:attribute>
            <xsl:attribute name="qualifier">iso</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- SUBJECT -> dc.subject ======================================== -->
    <xsl:template match="/mods:mods/mods:subject/mods:topic
                        | /mods:mods/mods:subject/mods:name/mods:displayForm
                        | /mods:classification">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">subject</xsl:attribute>
            <xsl:call-template name="lang"/>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <xsl:template match="/mods:mods/mods:subject/mods:geographic">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">coverage</xsl:attribute>
            <xsl:attribute name="qualifier">spatial</xsl:attribute>
            <xsl:call-template name="lang"/>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <xsl:template match="/mods:mods/mods:subject/mods:temporal">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">coverage</xsl:attribute>
            <xsl:attribute name="qualifier">temporal</xsl:attribute>
            <xsl:call-template name="lang"/>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- ORIGIN_INFO ================================================== -->
    <!--   * dateIssued -> dc.date.issued -->
    <!--   * dateOther[@type='enactment'] -> dc.date.enactment -->
    <!--   * recordInfo/recordCreationDate -> dc.date.created -->
    <xsl:template match="/mods:mods/mods:originInfo/mods:dateIssued">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">date</xsl:attribute>
            <xsl:attribute name="qualifier">issued</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <xsl:template match="/mods:mods/mods:originInfo/mods:dateOther[@type='enactment']">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">date</xsl:attribute>
            <xsl:attribute name="qualifier">enactment</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <xsl:template match="/mods:mods/mods:recordInfo/mods:recordCreationDate">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">date</xsl:attribute>
            <xsl:attribute name="qualifier">created</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- PROVENANCE =================================================== -->
    <xsl:template match="/mods:mods/mods:note[@type='acquisition']">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">provenance</xsl:attribute>
            <xsl:call-template name="lang"/>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Description -->

    <!-- AUTHORS ====================================================== -->
    <!--   Every person or organization goes into `dc.contributor.author`, whatever its role, with the    -->
    <!--   grouped fields at the same position (placeholder when unknown):                                 -->
    <!--     * `authors.role`     : MARC relator code (`aut`, `ill`, `edc`, `wpr`...) or, without code, the -->
    <!--                            text term (`Accord du privilège et validation`, `Promulgateur`...)       -->
    <!--     * `authors.lifespan` : `namePart[@type='date']` without parentheses ("1527-1598")             -->
    <!--     * `authors.alternativeName` : the other forms of the name (`displayForm`, untyped `namePart`),  -->
    <!--                            separated by " — ": the kanji/kana name of a romaji Japanese name       -->
    <!--   A name with several `mods:role` gives one value per role.                                       -->
    <!--   The name value is taken from, in this order:                                                   -->
    <!--     1. `displayForm` (académique ancienne, Orientalia, Imprim@Lex)                               -->
    <!--     2. `namePart[@type='family']`, `namePart[@type='given']` (no case found, safety net)         -->
    <!--     3. `namePart[@transliteration]` (Japanese romaji)                                            -->
    <!--     4. first untyped `namePart` (Japanese name known in one script only)                         -->
    <!--   Names into `mods:subject` are not authors: they are managed by the SUBJECT template.           -->
    <xsl:variable name="ALTERNATIVE_NAME_SEPARATOR"> — </xsl:variable>

    <xsl:template match="/mods:mods/mods:name">
        <xsl:variable name="name">
            <xsl:call-template name="nameValue"/>
        </xsl:variable>
        <xsl:if test="normalize-space($name)">
            <xsl:choose>
                <xsl:when test="mods:role">
                    <xsl:for-each select="mods:role">
                        <xsl:call-template name="authorGroup">
                            <xsl:with-param name="name" select="$name"/>
                            <xsl:with-param name="role">
                                <xsl:call-template name="roleValue"/>
                            </xsl:with-param>
                        </xsl:call-template>
                    </xsl:for-each>
                </xsl:when>
                <xsl:otherwise>
                    <xsl:call-template name="authorGroup">
                        <xsl:with-param name="name" select="$name"/>
                    </xsl:call-template>
                </xsl:otherwise>
            </xsl:choose>
        </xsl:if>
    </xsl:template>

    <!-- Context: `mods:name`. Build the name value -->
    <xsl:template name="nameValue">
        <xsl:variable name="family" select="normalize-space(mods:namePart[@type='family'])"/>
        <xsl:variable name="given" select="normalize-space(mods:namePart[@type='given'])"/>
        <xsl:choose>
            <xsl:when test="normalize-space(mods:displayForm[1])">
                <xsl:value-of select="normalize-space(mods:displayForm[1])"/>
            </xsl:when>
            <xsl:when test="$family and $given">
                <xsl:value-of select="concat($family, ', ', $given)"/>
            </xsl:when>
            <xsl:when test="$family or $given">
                <xsl:value-of select="concat($family, $given)"/>
            </xsl:when>
            <xsl:when test="normalize-space(mods:namePart[@transliteration][1])">
                <xsl:value-of select="normalize-space(mods:namePart[@transliteration][1])"/>
            </xsl:when>
            <xsl:otherwise>
                <xsl:value-of select="normalize-space(mods:namePart[not(@type)][1])"/>
            </xsl:otherwise>
        </xsl:choose>
    </xsl:template>

    <!-- Context: `mods:role`. The MARC relator code wins over the text term -->
    <xsl:template name="roleValue">
        <xsl:variable name="code" select="normalize-space(mods:roleTerm[@type='code'][1])"/>
        <xsl:choose>
            <xsl:when test="$code">
                <xsl:value-of select="$code"/>
            </xsl:when>
            <xsl:otherwise>
                <xsl:value-of select="normalize-space(mods:roleTerm[@type='text'][1])"/>
            </xsl:otherwise>
        </xsl:choose>
    </xsl:template>

    <!-- Context: `mods:name` or `mods:role`. Write one `dc.contributor.author` value and its grouped `authors.*` -->
    <!-- fields, for one role of the name                                                                         -->
    <xsl:template name="authorGroup">
        <xsl:param name="name"/>
        <xsl:param name="role"/>
        <xsl:variable name="name-element" select="ancestor-or-self::mods:name[1]"/>
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">contributor</xsl:attribute>
            <xsl:attribute name="qualifier">author</xsl:attribute>
            <!-- Language of the form used as main value (`namePart[@lang='ja']` of a kanji only name), else of the name -->
            <xsl:variable name="name-source" select="$name-element/*[normalize-space(.) = normalize-space($name)][1]"/>
            <xsl:call-template name="lang">
                <xsl:with-param name="node" select="$name-source | $name-element[not($name-source)]"/>
            </xsl:call-template>
            <xsl:value-of select="normalize-space($name)"/>
        </xsl:element>
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">authors</xsl:attribute>
            <xsl:attribute name="element">role</xsl:attribute>
            <xsl:call-template name="valueOrDefault">
                <xsl:with-param name="value" select="normalize-space($role)"/>
            </xsl:call-template>
        </xsl:element>
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">authors</xsl:attribute>
            <xsl:attribute name="element">lifespan</xsl:attribute>
            <xsl:call-template name="valueOrDefault">
                <xsl:with-param name="value"
                                select="normalize-space(translate($name-element/mods:namePart[@type='date'][1], '()', ''))"/>
            </xsl:call-template>
        </xsl:element>
        <!-- Every name form other than the main value, without duplicates, in document order -->
        <xsl:variable name="alternative-names">
            <xsl:for-each select="$name-element/mods:displayForm | $name-element/mods:namePart[not(@type)]">
                <xsl:variable name="form" select="normalize-space(.)"/>
                <xsl:variable name="previous-forms"
                              select="preceding-sibling::mods:displayForm | preceding-sibling::mods:namePart[not(@type)]"/>
                <xsl:if test="$form and $form != normalize-space($name)
                              and not($previous-forms[normalize-space(.) = $form])">
                    <xsl:value-of select="$ALTERNATIVE_NAME_SEPARATOR"/>
                    <xsl:value-of select="$form"/>
                </xsl:if>
            </xsl:for-each>
        </xsl:variable>
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">authors</xsl:attribute>
            <xsl:attribute name="element">alternativeName</xsl:attribute>
            <xsl:call-template name="valueOrDefault">
                <!-- Remove the leading separator -->
                <xsl:with-param name="value"
                                select="substring($alternative-names, string-length($ALTERNATIVE_NAME_SEPARATOR) + 1)"/>
            </xsl:call-template>
        </xsl:element>
    </xsl:template>
    <!-- Edition Location -->
    <xsl:template match="/mods:mods/mods:originInfo/mods:place/mods:placeTerm[@type='text']">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">digitization</xsl:attribute>
            <xsl:attribute name="element">edition</xsl:attribute>
            <xsl:attribute name="qualifier">location</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Publisher -->
    <xsl:template match="/mods:mods/mods:originInfo/mods:publisher">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">publisher</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Physical description -->
    <!-- Medium :: The medium of material for a resource-->
    <xsl:template match="/mods:mods/mods:physicalDescription/mods:form">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">format</xsl:attribute>
            <xsl:attribute name="qualifier">medium</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Extent :: The physical content information (pages, chapters, etc) -->
    <xsl:template match="/mods:mods/mods:physicalDescription/mods:extent">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">format</xsl:attribute>
            <xsl:attribute name="qualifier">extent</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Description note -->
    <xsl:template match="/mods:mods/mods:physicalDescription/mods:note">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">provenance</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Physical location -->
    <xsl:template match="/mods:mods/mods:note[not(@type='acquisition')]">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">description</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Library -->
    <xsl:template match="/mods:mods/mods:location/mods:physicalLocation[@type='place']">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">location</xsl:attribute>
            <xsl:attribute name="qualifier">library</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Library Location -->
    <xsl:template match="/mods:mods/mods:location/mods:physicalLocation[@type='cotation']">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">location</xsl:attribute>
            <xsl:attribute name="qualifier">libraryLocation</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Handle -->
    <xsl:template match="/mods:mods/mods:identifier[@type='hdl']">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">description</xsl:attribute>
            <xsl:attribute name="qualifier">provenance</xsl:attribute>
            <xsl:text>Original handle value [</xsl:text><xsl:value-of select="normalize-space(.)"/><xsl:text>]</xsl:text>
        </xsl:element>
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">identifier</xsl:attribute>
            <xsl:attribute name="qualifier">handle</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
    <!-- Source -->
    <xsl:template match="/mods:mods/mods:recordInfo/mods:recordContentSource">
        <xsl:element name="dim:field">
            <xsl:attribute name="mdschema">dc</xsl:attribute>
            <xsl:attribute name="element">source</xsl:attribute>
            <xsl:value-of select="normalize-space(.)"/>
        </xsl:element>
    </xsl:template>
</xsl:stylesheet>