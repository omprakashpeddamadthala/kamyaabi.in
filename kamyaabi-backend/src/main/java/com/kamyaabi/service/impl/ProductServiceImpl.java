package com.kamyaabi.service.impl;

import com.kamyaabi.config.ProductImageProperties;
import com.kamyaabi.dto.request.ProductRequest;
import com.kamyaabi.dto.response.ProductResponse;
import com.kamyaabi.dto.response.ProductSitemapResponse;
import com.kamyaabi.entity.Category;
import com.kamyaabi.entity.Product;
import com.kamyaabi.entity.ProductImage;
import com.kamyaabi.entity.ProductTag;
import com.kamyaabi.exception.BadRequestException;
import com.kamyaabi.exception.ResourceNotFoundException;
import com.kamyaabi.mapper.ProductMapper;
import com.kamyaabi.repository.CartItemRepository;
import com.kamyaabi.repository.CategoryRepository;
import com.kamyaabi.repository.OrderItemRepository;
import com.kamyaabi.repository.ProductImageRepository;
import com.kamyaabi.repository.ProductRepository;
import com.kamyaabi.repository.ProductTagRepository;
import com.kamyaabi.repository.ReviewRepository;
import com.kamyaabi.service.CloudinaryService;
import com.kamyaabi.service.ProductService;
import com.kamyaabi.util.CacheNames;
import com.kamyaabi.util.Slugifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Service
@Transactional
public class ProductServiceImpl implements ProductService {

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final ProductImageRepository productImageRepository;
    private final ProductTagRepository productTagRepository;
    private final ProductMapper productMapper;
    private final CloudinaryService cloudinaryService;
    private final ProductImageProperties imageProperties;
    private final ReviewRepository reviewRepository;
    private final CartItemRepository cartItemRepository;
    private final OrderItemRepository orderItemRepository;

    public ProductServiceImpl(ProductRepository productRepository,
                              CategoryRepository categoryRepository,
                              ProductImageRepository productImageRepository,
                              ProductTagRepository productTagRepository,
                              ProductMapper productMapper,
                              CloudinaryService cloudinaryService,
                              ProductImageProperties imageProperties,
                              ReviewRepository reviewRepository,
                              CartItemRepository cartItemRepository,
                              OrderItemRepository orderItemRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.productImageRepository = productImageRepository;
        this.productTagRepository = productTagRepository;
        this.productMapper = productMapper;
        this.cloudinaryService = cloudinaryService;
        this.imageProperties = imageProperties;
        this.reviewRepository = reviewRepository;
        this.cartItemRepository = cartItemRepository;
        this.orderItemRepository = orderItemRepository;
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = CacheNames.PRODUCTS, key = "#pageable.pageNumber + '-' + #pageable.pageSize")
    public Page<ProductResponse> getAllProducts(Pageable pageable) {
        log.debug("Fetching grouped active products, page: {}", pageable.getPageNumber());
        return productRepository.findGroupedActiveProducts(unsorted(pageable))
                .map(this::toResponseWithVariationCount);
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = CacheNames.PRODUCTS_BY_CATEGORY, key = "#categoryId + '-' + #pageable.pageNumber + '-' + #pageable.pageSize")
    public Page<ProductResponse> getProductsByCategory(Long categoryId, Pageable pageable) {
        log.debug("Fetching grouped products by category: {}", categoryId);
        return productRepository.findGroupedByCategoryId(categoryId, unsorted(pageable))
                .map(this::toResponseWithVariationCount);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ProductResponse> getProductsByTag(String tagSlug, Pageable pageable) {
        log.debug("Fetching grouped products by tag: {}", tagSlug);
        return productRepository.findGroupedByTagSlug(tagSlug, unsorted(pageable))
                .map(this::toResponseWithVariationCount);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ProductResponse> searchProducts(String keyword, Pageable pageable) {
        log.debug("Searching grouped products with keyword: {}", keyword);
        return productRepository.searchGroupedByKeyword(keyword, unsorted(pageable))
                .map(this::toResponseWithVariationCount);
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = CacheNames.PRODUCT_BY_ID, key = "#id")
    public ProductResponse getProductById(Long id) {
        log.debug("Fetching product by id: {}", id);
        Product product = productRepository.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
        List<Product> variations = productRepository.findVariations(
                product.getName(), product.getCategory().getId());
        return productMapper.toResponse(product, variations);
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = CacheNames.PRODUCT_BY_SLUG, key = "#slug")
    public ProductResponse getProductBySlug(String slug) {
        log.debug("Fetching product by slug: {}", slug);
        Product product = productRepository.findBySlugAndActiveTrue(slug)
                .orElseThrow(() -> new ResourceNotFoundException("Product with slug '" + slug + "' not found"));
        List<Product> variations = productRepository.findVariations(
                product.getName(), product.getCategory().getId());
        return productMapper.toResponse(product, variations);
    }

    private ProductResponse toResponseWithVariationCount(Product product) {
        long count = productRepository.countVariations(
                product.getName(), product.getCategory().getId());
        ProductResponse response = productMapper.toResponse(product);
        if (count <= 1) {
            return response;
        }
        return new ProductResponse(
                response.id(), response.name(), response.slug(), response.description(),
                response.price(), response.discountPrice(), response.imageUrl(), response.mainImageUrl(),
                response.images(), response.categoryId(), response.categoryName(), response.categorySlug(),
                response.tags(),
                response.stock(), response.weight(), response.unit(), response.shelfLife(),
                response.nutritionalInfo(), response.howToUse(), response.storageTips(),
                response.active(), response.createdAt(), response.updatedAt(), response.seoTitle(), response.seoDescription(),
                response.seoKeywords(), response.ogImageUrl(), response.canonicalUrl(),
                null, (int) count);
    }

    @Override
    @Transactional(readOnly = true)
    public String getSlugForId(Long id) {
        Product product = productRepository.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
        String slug = product.getSlug();
        if (slug == null || slug.isBlank()) {
            slug = resolveSlug(null, slugBase(product.getName(), product.getWeight(), product.getUnit()), product.getId());
            product.setSlug(slug);
            productRepository.save(product);
        }
        return slug;
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = CacheNames.FEATURED_PRODUCTS)
    public List<ProductResponse> getFeaturedProducts() {
        log.debug("Fetching featured products");
        return productRepository.findTop8ByActiveTrueOrderByCreatedAtDesc()
                .stream()
                .map(this::toResponseWithVariationCount)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProductSitemapResponse> getSitemapProducts() {
        return productRepository.findByActiveTrueOrderByUpdatedAtDesc().stream()
                .map(product -> new ProductSitemapResponse(
                        product.getSlug(),
                        product.getName(),
                        product.getCategory() != null ? product.getCategory().getSlug() : null,
                        product.getImageUrl(),
                        product.getMainImageUrl(),
                        product.getUpdatedAt(),
                        product.getCreatedAt()))
                .toList();
    }


    @Override
    @CacheEvict(value = {CacheNames.PRODUCTS, CacheNames.FEATURED_PRODUCTS, CacheNames.PRODUCTS_BY_CATEGORY}, allEntries = true)
    public ProductResponse createProduct(ProductRequest request,
                                         List<MultipartFile> images,
                                         int mainImageIndex) {
        log.info("Creating new product: {}", request.name());
        validateDiscountPrice(request);
        List<MultipartFile> files = images == null ? Collections.emptyList() : images;
        if (files.isEmpty()) {
            throw new BadRequestException("At least one product image is required");
        }
        if (files.size() > imageProperties.getMaxCount()) {
            throw new BadRequestException(
                    "Too many images: max " + imageProperties.getMaxCount() + " per product");
        }
        int mainIndex = Math.max(0, Math.min(mainImageIndex, files.size() - 1));

        Category category = categoryRepository.findById(request.categoryId())
                .orElseThrow(() -> new ResourceNotFoundException("Category", request.categoryId()));

        List<CloudinaryService.UploadResult> uploaded = new ArrayList<>(files.size());
        try {
            for (MultipartFile file : files) {
                uploaded.add(cloudinaryService.uploadImage(file));
            }
                Product product = productMapper.toEntity(request, category);
                product.setSlug(resolveSlug(null, slugBase(request.name(), request.weight(), request.unit()), null));
                applyTags(product, request.tagIds());
            for (int i = 0; i < uploaded.size(); i++) {
                CloudinaryService.UploadResult ur = uploaded.get(i);
                ProductImage img = ProductImage.builder()
                        .imageUrl(ur.secureUrl())
                        .publicId(ur.publicId())
                        .isMain(i == mainIndex)
                        .displayOrder(i)
                        .build();
                product.addImage(img);
            }
            if (product.getImageUrl() == null || product.getImageUrl().isBlank()) {
                product.setImageUrl(uploaded.get(mainIndex).secureUrl());
            }
            Product saved = productRepository.save(product);
            log.info("Product created with id: {} ({} images)", saved.getId(), uploaded.size());
            return productMapper.toResponse(saved);
        } catch (RuntimeException e) {
            for (CloudinaryService.UploadResult ur : uploaded) {
                cloudinaryService.deleteImage(ur.publicId());
            }
            throw e;
        }
    }

    @Override
    @CacheEvict(value = {CacheNames.PRODUCTS, CacheNames.PRODUCT_BY_ID, CacheNames.PRODUCT_BY_SLUG, CacheNames.FEATURED_PRODUCTS, CacheNames.PRODUCTS_BY_CATEGORY}, allEntries = true)
    public ProductResponse updateProduct(Long id,
                                         ProductRequest request,
                                         List<MultipartFile> newImages,
                                         Long mainImageId) {
        log.info("Updating product: {}", id);
        validateDiscountPrice(request);
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
        Category category = categoryRepository.findById(request.categoryId())
                .orElseThrow(() -> new ResourceNotFoundException("Category", request.categoryId()));
        String previousName = product.getName();
        String previousWeight = product.getWeight();
        String previousUnit = product.getUnit();
        productMapper.updateEntity(product, request, category);
        boolean nameChanged = previousName != null && !previousName.equals(request.name());
        boolean weightChanged = !Objects.equals(previousWeight, request.weight());
        boolean unitChanged = !Objects.equals(previousUnit, request.unit());
        if (product.getSlug() == null || product.getSlug().isBlank()
                || nameChanged || weightChanged || unitChanged) {
            product.setSlug(resolveSlug(null, slugBase(request.name(), request.weight(), request.unit()), product.getId()));
        }
        applyTags(product, request.tagIds());

        List<MultipartFile> toUpload = newImages == null ? Collections.emptyList() : newImages;
        int existingCount = product.getImages() == null ? 0 : product.getImages().size();
        if (existingCount + toUpload.size() > imageProperties.getMaxCount()) {
            throw new BadRequestException(
                    "Too many images: max " + imageProperties.getMaxCount() + " per product");
        }

        List<CloudinaryService.UploadResult> uploaded = new ArrayList<>(toUpload.size());
        try {
            for (MultipartFile file : toUpload) {
                uploaded.add(cloudinaryService.uploadImage(file));
            }
            int nextOrder = existingCount;
            for (CloudinaryService.UploadResult ur : uploaded) {
                ProductImage img = ProductImage.builder()
                        .imageUrl(ur.secureUrl())
                        .publicId(ur.publicId())
                        .isMain(false)
                        .displayOrder(nextOrder++)
                        .build();
                product.addImage(img);
            }

            if (mainImageId != null) {
                promoteMainImage(product, mainImageId);
            } else if (product.getImages() != null && !product.getImages().isEmpty()
                    && product.getImages().stream().noneMatch(i -> Boolean.TRUE.equals(i.getIsMain()))) {
                product.getImages().get(0).setIsMain(true);
            }

            Product saved = productRepository.save(product);
            log.info("Product updated: {} (added {} new images)", saved.getId(), uploaded.size());
            return productMapper.toResponse(saved);
        } catch (RuntimeException e) {
            for (CloudinaryService.UploadResult ur : uploaded) {
                cloudinaryService.deleteImage(ur.publicId());
            }
            throw e;
        }
    }

    private void promoteMainImage(Product product, Long mainImageId) {
        ProductImage target = product.getImages().stream()
                .filter(i -> i.getId() != null && i.getId().equals(mainImageId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("ProductImage", mainImageId));
        for (ProductImage img : product.getImages()) {
            img.setIsMain(img == target);
        }
    }

    private void validateDiscountPrice(ProductRequest request) {
        if (request.discountPrice() != null
                && request.discountPrice().compareTo(BigDecimal.ZERO) > 0
                && request.price() != null
                && request.discountPrice().compareTo(request.price()) >= 0) {
            throw new BadRequestException("Discount price must be less than the original price (MRP)");
        }
    }

    @Override
    @CacheEvict(value = {CacheNames.PRODUCTS, CacheNames.PRODUCT_BY_ID, CacheNames.PRODUCT_BY_SLUG,
            CacheNames.FEATURED_PRODUCTS, CacheNames.PRODUCTS_BY_CATEGORY}, allEntries = true)
    public void deleteProduct(Long id) {
        log.info("Hard-deleting product: {}", id);
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));

        List<ProductImage> images = new ArrayList<>(product.getImages());
        for (ProductImage img : images) {
            String publicId = img.getPublicId();
            if (publicId == null || publicId.isBlank()) continue;
            try {
                boolean deleted = cloudinaryService.deleteImage(publicId);
                if (!deleted) {
                    log.warn("Cloudinary refused delete for publicId={} (product {}); "
                            + "DB record will still be removed.", publicId, id);
                }
            } catch (RuntimeException ex) {
                log.warn("Cloudinary delete threw for publicId={} (product {}); "
                        + "DB record will still be removed.", publicId, id, ex);
            }
        }

        int reviews = reviewRepository.deleteAllByProductId(id);
        int cartItems = cartItemRepository.deleteAllByProductId(id);
        int orderItems = orderItemRepository.deleteAllByProductId(id);
        log.info("Cascade-deleted dependents for product {}: reviews={}, cartItems={}, orderItems={}",
                id, reviews, cartItems, orderItems);

        productRepository.delete(product);
        log.info("Product hard-deleted: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ProductResponse> searchAdminProducts(String keyword,
                                                     Long categoryId,
                                                     Boolean active,
                                                     Pageable pageable) {
        String kw = keyword == null ? "" : keyword.trim();
        log.debug("Admin product search: keyword='{}' categoryId={} active={}", kw, categoryId, active);
        return productRepository.searchAdmin(kw, categoryId, active, pageable)
                .map(productMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public ProductResponse getAdminProductById(Long id) {
        log.debug("Admin fetch product by id: {}", id);
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
        return productMapper.toResponse(product);
    }

    @Override
    @CacheEvict(value = {CacheNames.PRODUCTS, CacheNames.PRODUCT_BY_ID, CacheNames.PRODUCT_BY_SLUG, CacheNames.FEATURED_PRODUCTS, CacheNames.PRODUCTS_BY_CATEGORY}, allEntries = true)
    public ProductResponse restoreProduct(Long id) {
        log.info("Restoring product: {}", id);
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
        product.setActive(true);
        Product saved = productRepository.save(product);
        return productMapper.toResponse(saved);
    }

    @Override
    @CacheEvict(value = {CacheNames.PRODUCTS, CacheNames.PRODUCT_BY_ID, CacheNames.PRODUCT_BY_SLUG, CacheNames.FEATURED_PRODUCTS, CacheNames.PRODUCTS_BY_CATEGORY}, allEntries = true)
    public ProductResponse setProductActive(Long id, boolean active) {
        log.info("Toggling product {} active -> {}", id, active);
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
        product.setActive(active);
        Product saved = productRepository.save(product);
        return productMapper.toResponse(saved);
    }

    @Override
    @CacheEvict(value = {CacheNames.PRODUCTS, CacheNames.PRODUCT_BY_ID, CacheNames.PRODUCT_BY_SLUG, CacheNames.FEATURED_PRODUCTS, CacheNames.PRODUCTS_BY_CATEGORY}, allEntries = true)
    public void deleteProductImage(Long productId, Long imageId) {
        log.info("Deleting image {} from product {}", imageId, productId);
        ProductImage image = productImageRepository.findByIdAndProductId(imageId, productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductImage", imageId));
        long remaining = productImageRepository.countByProductId(productId) - 1;
        if (remaining < 1) {
            throw new BadRequestException(
                    "Cannot delete the last image — products must have at least one image");
        }
        boolean wasMain = Boolean.TRUE.equals(image.getIsMain());
        cloudinaryService.deleteImage(image.getPublicId());
        productImageRepository.delete(image);
        if (wasMain) {
            List<ProductImage> remainingImages =
                    productImageRepository.findByProductIdOrderByDisplayOrderAsc(productId);
            if (!remainingImages.isEmpty()) {
                productImageRepository.clearMainFlagForProduct(productId);
                ProductImage newMain = remainingImages.get(0);
                newMain.setIsMain(true);
                productImageRepository.save(newMain);
            }
        }
    }

    static String slugBase(String name, String weight, String unit) {
        StringBuilder sb = new StringBuilder(name);
        if (weight != null && !weight.isBlank()) {
            sb.append(' ').append(weight.trim());
            if (unit != null && !unit.isBlank()) {
                sb.append(unit.trim());
            }
        }
        return sb.toString();
    }

    String resolveSlug(String requested, String name, Long currentId) {
        String base = (requested != null && !requested.isBlank())
                ? requested.trim().toLowerCase(Locale.ROOT)
                : Slugifier.slugify(name);
        if (base.isEmpty()) {
            throw new BadRequestException("Unable to derive slug from product name");
        }
        String candidate = base;
        int suffix = 2;
        while (slugTaken(candidate, currentId)) {
            candidate = base + "-" + suffix++;
        }
        return candidate;
    }

    private boolean slugTaken(String slug, Long currentId) {
        return currentId == null
                ? productRepository.existsBySlug(slug)
                : productRepository.existsBySlugAndIdNot(slug, currentId);
    }

    private void applyTags(Product product, Set<Long> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            product.setTags(new HashSet<>());
            return;
        }
        Set<ProductTag> tags = new HashSet<>(productTagRepository.findByIdIn(tagIds));
        product.setTags(tags);
    }

    public static String slugify(String name) {
        return Slugifier.slugify(name);
    }

    private static Pageable unsorted(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
    }
}
