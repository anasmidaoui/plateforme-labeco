package ma.labeco.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import ma.labeco.catalog.admin.AdminDtos.AdminBrand;
import ma.labeco.catalog.admin.AdminDtos.AdminProduct;
import ma.labeco.catalog.admin.AdminDtos.BrandUpdate;
import ma.labeco.catalog.admin.AdminDtos.NewBrand;
import ma.labeco.catalog.admin.AdminDtos.NewProduct;
import ma.labeco.catalog.admin.AdminDtos.ProductUpdate;
import ma.labeco.catalog.admin.CatalogAdminRepository.ProductFields;
import ma.labeco.catalog.admin.CatalogAdminRepository.ProductKey;
import ma.labeco.common.core.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CatalogAdminServiceTest {

    private CatalogAdminRepository repo;
    private CatalogAdminService service;

    private static ProductUpdate update(String cas) {
        return new ProductUpdate(" Gants nitrile ", "Gants", "VWR", "gants", cas, null, null, "  ",
                List.of("Sans poudre", " "), List.of("nitrile"), false, true);
    }

    @BeforeEach
    void setUp() {
        repo = mock(CatalogAdminRepository.class);
        service = new CatalogAdminService(repo);
        when(repo.productCategoryId("gants")).thenReturn(Optional.of(12L));
        when(repo.brandId("VWR")).thenReturn(3L);
        when(repo.find(any())).thenReturn(Optional.of(new AdminProduct("5", "gants-nitrile", "Gants nitrile",
                "Gants", "VWR", "gants", "Gants", "epi", null, null, null, null, List.of(), List.of(), false, true,
                true, null, List.of())));
    }

    @Test
    void enregistreUneFicheNettoyee() {
        when(repo.findKey("gants-nitrile")).thenReturn(Optional.of(new ProductKey(5L, null)));

        service.update("gants-nitrile", update("9002-88-4"));

        ArgumentCaptor<ProductFields> saved = ArgumentCaptor.forClass(ProductFields.class);
        verify(repo).update(eq(5L), saved.capture());
        assertThat(saved.getValue().name()).isEqualTo("Gants nitrile");
        assertThat(saved.getValue().categoryId()).isEqualTo(12L);
        assertThat(saved.getValue().brandId()).isEqualTo(3L);
        assertThat(saved.getValue().cas()).isEqualTo("9002-88-4");
        assertThat(saved.getValue().description()).isNull();
        assertThat(saved.getValue().highlights()).containsExactly("Sans poudre");
        assertThat(saved.getValue().isPromo()).isTrue();
    }

    @Test
    void unCasDejaEnBaseNEstPasReverifie() {
        // CAS importe avec un chiffre de controle faux : la fiche reste modifiable.
        when(repo.findKey("gants-nitrile")).thenReturn(Optional.of(new ProductKey(5L, "75-05-9")));

        service.update("gants-nitrile", update("75-05-9"));

        verify(repo).update(eq(5L), any());
    }

    @Test
    void unNouveauCasFauxEstRefuse() {
        when(repo.findKey("gants-nitrile")).thenReturn(Optional.of(new ProductKey(5L, null)));

        assertThatThrownBy(() -> service.update("gants-nitrile", update("75-05-9")))
                .isInstanceOf(BusinessException.class);
        verify(repo, never()).update(anyLong(), any());
    }

    @Test
    void refuseUneCategorieInconnue() {
        when(repo.findKey("gants-nitrile")).thenReturn(Optional.of(new ProductKey(5L, null)));
        when(repo.productCategoryId("gants")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update("gants-nitrile", update(null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Catégorie inconnue");
    }

    @Test
    void laCreationRefuseUneReferenceExistante() {
        when(repo.refTaken("112-4193")).thenReturn(true);

        assertThatThrownBy(() -> service.create(new NewProduct("Gants", "Gants", null, "gants", null, null, null,
                " 112-4193 ", "Boîte de 100", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("existe déjà");
        verify(repo, never()).insert(any(), any());
    }

    @Test
    void laCreationAjouteLaFicheEtSonPremierConditionnement() {
        when(repo.uniqueProductSlug("Gants nitrile bleus")).thenReturn("gants-nitrile-bleus");
        when(repo.insert(eq("gants-nitrile-bleus"), any())).thenReturn(77L);

        service.create(new NewProduct("Gants nitrile bleus", "Gants bleus", "VWR", "gants", null, null, null,
                "NEW-001", "Boîte de 100", "boîte"));

        verify(repo).insertVariant(77L, "NEW-001", "Boîte de 100", "boîte");
    }

    @Test
    void ajouteUneMarqueNettoyee() {
        when(repo.insertBrand("Sartorius", "https://www.sartorius.com")).thenReturn(9L);
        when(repo.findBrand(9L)).thenReturn(Optional.of(
                new AdminBrand("sartorius", "Sartorius", "https://www.sartorius.com", null, 0, 0, "2026-11-04")));

        AdminBrand brand = service.createBrand(new NewBrand("  Sartorius ", " www.sartorius.com "));

        assertThat(brand.slug()).isEqualTo("sartorius");
        verify(repo).insertBrand("Sartorius", "https://www.sartorius.com");
    }

    @Test
    void refuseUneMarqueDejaPresenteQuelleQueSoitLaCasse() {
        when(repo.brandExists("vwr")).thenReturn(true);

        assertThatThrownBy(() -> service.createBrand(new NewBrand("vwr", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("existe déjà");
        verify(repo, never()).insertBrand(any(), any());
    }

    @Test
    void leSiteDeLaMarqueEstFacultatifMaisDoitEtreUneAdresse() {
        assertThat(CatalogAdminService.website("  ")).isNull();
        assertThat(CatalogAdminService.website("http://merck.ma/fr")).isEqualTo("http://merck.ma/fr");
        assertThatThrownBy(() -> CatalogAdminService.website("pas une adresse"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void renommeUneMarqueSansToucherASonSlug() {
        when(repo.updateBrand("asus", "ASUS", "https://www.asus.com/fr/")).thenReturn(true);
        when(repo.findBrand("asus")).thenReturn(Optional.of(
                new AdminBrand("asus", "ASUS", "https://www.asus.com/fr/", null, 0, 0, "2026-11-05")));

        AdminBrand brand = service.updateBrand("asus", new BrandUpdate(" ASUS ", "www.asus.com/fr/"));

        assertThat(brand.slug()).isEqualTo("asus");
        verify(repo).brandNameTaken("ASUS", "asus");
        verify(repo).updateBrand("asus", "ASUS", "https://www.asus.com/fr/");
    }

    @Test
    void refuseLeNomDUneAutreMarque() {
        when(repo.brandNameTaken("Merck", "asus")).thenReturn(true);

        assertThatThrownBy(() -> service.updateBrand("asus", new BrandUpdate("Merck", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("existe déjà");
        verify(repo, never()).updateBrand(any(), any(), any());
    }

    @Test
    void signaleUneMarqueInconnue() {
        assertThatThrownBy(() -> service.updateBrand("inconnue", new BrandUpdate("Inconnue", null)))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("BRAND_NOT_FOUND");
    }

    @Test
    void reconnaitLImageAuContenuDuFichier() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        byte[] webp = {'R', 'I', 'F', 'F', 1, 2, 3, 4, 'W', 'E', 'B', 'P', 'V', 'P'};
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script/></svg>".getBytes();

        assertThat(CatalogAdminService.imageType(png)).isEqualTo("image/png");
        assertThat(CatalogAdminService.imageType(jpeg)).isEqualTo("image/jpeg");
        assertThat(CatalogAdminService.imageType(webp)).isEqualTo("image/webp");
        assertThat(CatalogAdminService.imageType(svg)).isNull();
        assertThat(CatalogAdminService.imageType(new byte[] {(byte) 0x89, 'P'})).isNull();
    }

    @Test
    void enregistreUnLogoAvecLeTypeLuDansLeFichier() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
        when(repo.saveLogo("asus", png, "image/png")).thenReturn(true);
        when(repo.findBrand("asus")).thenReturn(Optional.of(new AdminBrand("asus", "ASUS", null,
                "/api/catalog/brands/asus/logo?v=1", 0, 0, "2026-11-05")));

        assertThat(service.setBrandLogo("asus", png).logoUrl()).startsWith("/api/catalog/brands/asus/logo");
    }

    @Test
    void refuseUnLogoQuiNEstPasUneImageOuTropLourd() {
        assertThatThrownBy(() -> service.setBrandLogo("asus", "<svg/>".getBytes()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("PNG, JPEG ou WebP");
        byte[] huge = new byte[CatalogAdminService.MAX_LOGO_BYTES + 1];
        huge[0] = (byte) 0xFF;
        huge[1] = (byte) 0xD8;
        huge[2] = (byte) 0xFF;
        assertThatThrownBy(() -> service.setBrandLogo("asus", huge))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("trop lourd");
        verify(repo, never()).saveLogo(any(), any(), any());
    }

    @Test
    void uneModificationSansChangementNEncombrePasLHistorique() {
        when(repo.findKey("gants-nitrile")).thenReturn(Optional.of(new ProductKey(5L, null)));

        service.update("gants-nitrile", update("9002-88-4"), "admin@labeco.ma");

        // La fiche simulée ne change pas entre avant et après : rien à inscrire.
        verify(repo, org.mockito.Mockito.never()).recordEvent(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyString(), any(), any());
    }

    @Test
    void lArchivageEstInscritALHistoriqueAvecSonAuteur() {
        when(repo.setActive("gants-nitrile", false)).thenReturn(true);

        service.setActive("gants-nitrile", false, "admin@labeco.ma");

        verify(repo).recordEvent(5L, "archived", "admin@labeco.ma", java.util.List.of());
    }

    @Test
    void lesChangementsSontDecritsChampParChamp() {
        AdminDtos.AdminProduct before = product("VWR", "Gants nitrile", false);
        AdminDtos.AdminProduct after = product("Merck", "Gants nitrile", true);

        org.assertj.core.api.Assertions.assertThat(ProductChanges.between(before, after)).containsExactly(
                new AdminDtos.FieldChange("Marque", "VWR", "Merck"),
                new AdminDtos.FieldChange("Promotion", "Non", "Oui"));
    }

    private static AdminDtos.AdminProduct product(String brand, String name, boolean promo) {
        return new AdminDtos.AdminProduct("5", "gants-nitrile", name, "Gants", brand, "gants", "Gants", "consommables",
                null, null, null, null, java.util.List.of(), java.util.List.of(), false, promo, true, null,
                java.util.List.of());
    }
}
