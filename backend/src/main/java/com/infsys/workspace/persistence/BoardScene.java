package com.infsys.workspace.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Objects;

@Entity
@Table(name = "board_scenes")
public class BoardScene {
    @Id
    private Long lessonId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private JsonNode sceneData;
    @Version
    private Integer version;

    protected BoardScene() {}

    public BoardScene(long lessonId, JsonNode sceneData) {
        this.lessonId = lessonId;
        setSceneData(sceneData);
    }

    public Long getLessonId() { return lessonId; }
    public JsonNode getSceneData() { return sceneData.deepCopy(); }
    public Integer getVersion() { return version; }
    public void setSceneData(JsonNode sceneData) { this.sceneData = Objects.requireNonNull(sceneData).deepCopy(); }
}