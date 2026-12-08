package io.github.dengmeiluan.esquerystudio.boot3fixtures;

import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

/** Test-only @Document fixture, outside the application base package. */
@Document(indexName = "mapped_orders")
public class MappedOrder {
    @Field(type = FieldType.Keyword)
    public String code;

    @Field(type = FieldType.Text, analyzer = "standard")
    public String title;
}
