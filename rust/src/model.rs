use serde::Deserialize;

#[derive(Debug, PartialEq, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Equipment {
    Barbell,
    Dumbbell,
    #[serde(rename = "body only")]
    BodyOnly,
    Kettlebells,
    #[serde(rename = "exercise ball")]
    ExerciseBall,
    Cable,
    Bands,
    #[serde(rename = "foam roll")]
    FoamRoll,
    Machine,
    #[serde(rename = "medicine ball")]
    MedicineBall,
    #[serde(rename = "e-z curl bar")]
    EZCurlBar,
    Other,
}

#[derive(Debug, PartialEq, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Muscle {
    Abdominals,
    Abductors,
    Adductors,
    Biceps,
    Calves,
    Chest,
    Forearms,
    Glutes,
    Hamstrings,
    Lats,
    #[serde(rename = "lower back")]
    LowerBack,
    #[serde(rename = "middle back")]
    MiddleBack,
    Neck,
    Quadriceps,
    Shoulders,
    Traps,
    Triceps,
}

#[derive(Debug, PartialEq, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Force {
    Pull,
    Push,
    Static,
}

#[derive(Debug, PartialEq, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Level {
    Beginner,
    Intermediate,
    Expert,
}

#[derive(Debug, PartialEq, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Mechanic {
    Compound,
    Isolation,
}

#[derive(Debug, PartialEq, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Category {
    Strength,
    Stretching,
    Plyometrics,
    Powerlifting,
    #[serde(rename = "olympic weightlifting")]
    OlympicWeightlifting,
    Strongman,
    Cardio,
}

// One exercise from the exercises.json
#[derive(Debug, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct Exercise {
    pub name: String,
    pub force: Option<Force>,
    pub level: Level,
    pub mechanic: Option<Mechanic>,
    pub equipment: Option<Equipment>,
    pub primary_muscles: Vec<Muscle>,
    pub secondary_muscles: Vec<Muscle>,
    pub instructions: Vec<String>,
    pub category: Category,
    pub images: Vec<String>,
    pub id: String,
}
