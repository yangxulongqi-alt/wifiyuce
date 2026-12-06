package com.wifidiag.fingerprint.ml;

import com.wifidiag.fingerprint.data.FingerprintSample;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** 训练与评估入口。所有计算均为纯 Java，便于单元测试。 */
public final class KnnTrainer {

    private static final int MIN_SAMPLES = 4;

    private KnnTrainer() {
    }

    public static KnnModel train(List<FingerprintSample> rawSamples, KnnConfig config) {
        if (config == null) {
            config = new KnnConfig();
        }
        config.validate();
        if (rawSamples == null || rawSamples.isEmpty()) {
            throw new IllegalArgumentException("指纹库没有样本，请先完成采集");
        }

        List<TrainSample> samples = DatasetBuilder.build(rawSamples);
        if (samples.size() < MIN_SAMPLES) {
            throw new IllegalArgumentException("有效样本数不足（" + samples.size()
                    + " 条，至少需要 " + MIN_SAMPLES + " 条）");
        }
        Set<Integer> floors = new TreeSet<>();
        for (TrainSample sample : samples) {
            floors.add(sample.floor);
        }
        if (floors.size() < 2) {
            throw new IllegalArgumentException("至少需要两个楼层的指纹数据才能训练楼层模型");
        }

        DatasetSplitter.Split split = DatasetSplitter.split(samples);
        if (split.train.isEmpty() || split.test.isEmpty()) {
            throw new IllegalArgumentException("训练集或测试集为空，请检查采集数据");
        }
        List<String> features = FingerprintFeatureBuilder.buildFeatureList(split.train, config);
        if (features.isEmpty()) {
            throw new IllegalArgumentException("训练样本没有可用的 AP 特征");
        }

        KnnModel model = new KnnModel();
        model.config = config.copy();
        model.algorithm = KnnModel.ALGORITHM;
        model.trainedAt = System.currentTimeMillis();
        model.features.addAll(features);
        for (TrainSample sample : split.train) {
            ModelVector vector = new ModelVector();
            vector.label = sample.floor;
            vector.pointId = sample.pointId;
            vector.groupKey = sample.groupKey;
            vector.values = FingerprintFeatureBuilder.toVector(sample, features);
            model.vectors.add(vector);
        }

        model.report = evaluate(split, model);
        return model;
    }

    private static TrainReport evaluate(DatasetSplitter.Split split, KnnModel model) {
        TrainReport report = new TrainReport();
        report.trainSampleCount = split.train.size();
        report.testSampleCount = split.test.size();
        report.featureCount = model.features.size();
        report.warnings.addAll(split.warnings);

        Set<Integer> classSet = new TreeSet<>();
        for (TrainSample sample : split.train) {
            classSet.add(sample.floor);
        }
        for (TrainSample sample : split.test) {
            classSet.add(sample.floor);
        }
        report.classes.addAll(classSet);
        report.classCount = report.classes.size();

        Map<Integer, Integer> classIndex = new HashMap<>();
        for (int i = 0; i < report.classes.size(); i++) {
            classIndex.put(report.classes.get(i), i);
        }
        report.confusion = new int[report.classes.size()][report.classes.size() + 1];

        Map<Integer, Integer> testCounts = new HashMap<>();
        Map<Integer, Integer> correctCounts = new HashMap<>();
        int correct = 0;
        int recognized = 0;
        double distanceSum = 0.0;

        for (TrainSample sample : split.test) {
            double[] query = FingerprintFeatureBuilder.toVector(sample, model.features);
            KnnClassifier.Prediction prediction = KnnClassifier.predict(query, model);

            TestDetail detail = new TestDetail();
            detail.sampleId = sample.sampleId;
            detail.pointId = sample.pointId;
            detail.groupKey = sample.groupKey;
            detail.actualFloor = sample.floor;
            detail.score = prediction.score;
            detail.distance = prediction.distance;
            detail.matchedApCount = prediction.matchedApCount;
            detail.reason = prediction.reason;

            Integer actualIndex = classIndex.get(sample.floor);
            if (actualIndex == null) {
                continue;
            }
            Integer testCount = testCounts.get(sample.floor);
            testCounts.put(sample.floor, testCount == null ? 1 : testCount + 1);

            if (prediction.recognized) {
                detail.recognized = true;
                detail.predictedFloor = prediction.floor;
                recognized++;
                distanceSum += prediction.distance;
                Integer predictedIndex = classIndex.get(prediction.floor);
                int column = predictedIndex == null
                        ? report.classes.size() : predictedIndex;
                report.confusion[actualIndex][column]++;
                if (prediction.floor == sample.floor) {
                    correct++;
                    Integer correctCount = correctCounts.get(sample.floor);
                    correctCounts.put(sample.floor,
                            correctCount == null ? 1 : correctCount + 1);
                }
            } else {
                detail.recognized = false;
                detail.predictedFloor = null;
                report.confusion[actualIndex][report.classes.size()]++;
            }
            report.details.add(detail);
        }

        report.accuracy = report.testSampleCount == 0
                ? 0.0 : (double) correct / report.testSampleCount;
        report.unrecognizedCount = report.testSampleCount - recognized;
        report.averageMatchDistance = recognized == 0 ? 0.0 : distanceSum / recognized;

        for (Integer floor : report.classes) {
            Integer count = testCounts.get(floor);
            report.perFloorTestCount.add(count == null ? 0 : count);
            Integer correctForFloor = correctCounts.get(floor);
            if (count == null || count == 0) {
                report.perFloorAccuracy.add(Double.NaN);
            } else {
                report.perFloorAccuracy.add(
                        (double) (correctForFloor == null ? 0 : correctForFloor) / count);
            }
        }

        if (report.testSampleCount < 5) {
            report.warnings.add("测试样本较少（" + report.testSampleCount
                    + " 条），评估指标波动可能较大");
        }
        for (Integer floor : report.classes) {
            boolean trained = false;
            for (ModelVector vector : model.vectors) {
                if (vector.label == floor) {
                    trained = true;
                    break;
                }
            }
            if (!trained) {
                report.warnings.add("楼层 F" + floor
                        + " 没有训练样本，模型无法识别该楼层");
            }
        }
        return report;
    }

    public static List<String> describeGroups(List<TrainSample> samples) {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, Integer> entry
                : DatasetBuilder.groupSizes(samples).entrySet()) {
            lines.add(entry.getKey() + "：" + entry.getValue() + " 帧");
        }
        return lines;
    }
}
