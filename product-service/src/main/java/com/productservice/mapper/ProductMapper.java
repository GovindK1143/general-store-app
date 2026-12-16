
package com.productservice.mapper;

import org.springframework.stereotype.Component;

import com.productservice.dto.ProductCreateRequest;
import com.productservice.dto.ProductResponse;
import com.productservice.dto.ProductUpdateRequest;
import com.productservice.model.Product;

@Component
public class ProductMapper {

    public Product toEntity(ProductCreateRequest request) {

        Product product = new Product();

        product.setName(request.getName());
        product.setBrand(request.getBrand());
        product.setCategory(request.getCategory());
        product.setDescription(request.getDescription());
        product.setImageUrl(request.getImageUrl());
        product.setUnit(request.getUnit());

        product.setMrp(request.getMrp());
        product.setSellingPrice(request.getSellingPrice());
        product.setStock(request.getStock());

        product.setActive(request.getActive());
        product.setFeatured(request.getFeatured());
        product.setFeaturedOrder(request.getFeaturedOrder());

        product.setSku(request.getSku());
        product.setBarcode(request.getBarcode());
        product.setHsnCode(request.getHsnCode());
        product.setTaxCategoryCode(request.getTaxCategoryCode());
        product.setGstRate(request.getGstRate());

        product.setSellingPriceIncludesGst(
                request.getSellingPriceIncludesGst()
        );

        return product;
    }

    public Product toUpdateEntity(ProductUpdateRequest request) {

        Product product = new Product();

        product.setName(request.getName());
        product.setBrand(request.getBrand());
        product.setCategory(request.getCategory());
        product.setDescription(request.getDescription());
        product.setImageUrl(request.getImageUrl());
        product.setUnit(request.getUnit());

        product.setMrp(request.getMrp());
        product.setSellingPrice(request.getSellingPrice());
        product.setStock(request.getStock());

        product.setActive(request.getActive());
        product.setFeatured(request.getFeatured());
        product.setFeaturedOrder(request.getFeaturedOrder());

        product.setSku(request.getSku());
        product.setBarcode(request.getBarcode());
        product.setHsnCode(request.getHsnCode());
        product.setTaxCategoryCode(request.getTaxCategoryCode());
        product.setGstRate(request.getGstRate());

        product.setSellingPriceIncludesGst(
                request.getSellingPriceIncludesGst()
        );

        return product;
    }

    public ProductResponse toResponse(Product product) {

        return new ProductResponse(
                product.getId(),
                product.getName(),
                product.getBrand(),
                product.getCategory(),
                product.getDescription(),
                product.getImageUrl(),
                product.getUnit(),
                product.getMrp(),
                product.getSellingPrice(),
                product.getStock(),
                product.getActive(),
                product.getFeatured(),
                product.getFeaturedOrder(),
                product.getSku(),
                product.getBarcode(),
                product.getHsnCode(),
                product.getTaxCategoryCode(),
                product.getGstRate(),
                product.getSellingPriceIncludesGst()
        );
    }
}
