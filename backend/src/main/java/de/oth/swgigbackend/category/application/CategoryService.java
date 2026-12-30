package de.oth.swgigbackend.category.application;

import de.oth.swgigbackend.category.api.CategoryRequest;
import de.oth.swgigbackend.category.api.CategoryResponse;
import de.oth.swgigbackend.category.domain.Category;
import de.oth.swgigbackend.category.persistence.CategoryRepository;
import de.oth.swgigbackend.extra.api.ExtraDetails;
import de.oth.swgigbackend.menu.api.dto.MenuResponse;
import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.menu.persistence.MenuCategoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class CategoryService {
    private final CategoryRepository categoryRepository;
    private final MenuCategoryRepository menuCategoryRepository;

    public CategoryService(CategoryRepository categoryRepository, MenuCategoryRepository menuCategoryRepository) {
        this.categoryRepository = categoryRepository;
        this.menuCategoryRepository = menuCategoryRepository;
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> getCategories() {
        return categoryRepository.findAll().stream().map(CategoryResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public CategoryResponse getCategory(UUID categoryId) {
        return CategoryResponse.from(requireCategory(categoryId));
    }

    @Transactional(readOnly = true)
    public List<MenuResponse> getCategoryMenus(UUID categoryId) {
        if (!categoryRepository.existsById(categoryId))
            throw new CategoryNotFoundException();

        return menuCategoryRepository.findMenusByCategoryId(categoryId).stream()
                .map(MenuResponse::from)
                .toList();
    }

    @Transactional
    public CategoryResponse createCategory(CategoryRequest request) {
        if (request.lifecycleStatus() == LifecycleStatus.ARCHIVED)
            throw new ArchivedCategoryException();

        if (categoryRepository.existsByInternalName(request.internalName()))
            throw new DuplicateCategoryInternalNameException();

        var category = new Category(request.displayName(), request.internalName(), request.lifecycleStatus());
        category.replaceExtras(ExtraDetails.toDomainList(request.extras()));
        return CategoryResponse.from(categoryRepository.save(category));
    }

    @Transactional
    public CategoryResponse updateCategory(UUID categoryId, CategoryRequest request) {
        var category = requireCategoryForUpdate(categoryId);

        if (category.getLifecycleStatus() == LifecycleStatus.ARCHIVED || request.lifecycleStatus() == LifecycleStatus.ARCHIVED)
            throw new ArchivedCategoryException();

        // Check if internal name is already taken by another category (even archived ones)
        if (categoryRepository.existsByInternalNameAndIdNot(request.internalName(), categoryId))
            throw new DuplicateCategoryInternalNameException();

        category.setDisplayName(request.displayName());
        category.setInternalName(request.internalName());
        category.setLifecycleStatus(request.lifecycleStatus());
        category.replaceExtras(ExtraDetails.toDomainList(request.extras()));

        // Hibernate persists the changes when the transaction commits.
        return CategoryResponse.from(category);
    }

    @Transactional
    public void deleteCategory(UUID categoryId) {
        var category = requireCategoryForUpdate(categoryId);
        category.setLifecycleStatus(LifecycleStatus.ARCHIVED);
    }

    // Wrapper for exception throwing on not found
    private Category requireCategory(UUID categoryId) {
        return categoryRepository.findById(categoryId).orElseThrow(CategoryNotFoundException::new);
    }

    // Category uses this lock to serialize edits and archiving. Product has @Version for status changes.
    private Category requireCategoryForUpdate(UUID categoryId) {
        return categoryRepository.findByIdForUpdate(categoryId).orElseThrow(CategoryNotFoundException::new);
    }
}
