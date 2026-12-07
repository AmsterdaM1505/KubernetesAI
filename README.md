# Анализ тональности в Kubernetes

Java 21 и Spring Boot 3.5.8 загружают локальную модель логистической регрессии при старте. API анализирует англоязычный текст и возвращает `positive`, `negative` или `neutral`. При близком к нулю значении логита модель воздерживается от бинарного решения и возвращает `neutral`.

## Что нужно для запуска

Нужны Docker с Linux-контейнерами, Minikube, kubectl и Helm 3. Команды ниже рассчитаны на PowerShell 7 и выполняются из корня проекта. Бинарник Minikube можно получить из [официальных релизов](https://github.com/kubernetes/minikube/releases/tag/v1.39.0). Для стенда использованы Minikube 1.39.0, Kubernetes 1.37.0 и Helm 3.19.2.

## Развёртывание

```powershell
$labRuntime = New-Item -ItemType Directory -Force .runtime
$env:MINIKUBE_HOME = $labRuntime.FullName
$env:KUBECONFIG = Join-Path $labRuntime.FullName 'kubeconfig'

minikube start -p sentiment-final --driver=docker --container-runtime=containerd `
  --cpus=4 --memory=8192 --nodes=2 --wait=all
minikube -p sentiment-final addons enable metrics-server
kubectl get nodes

docker build --progress plain -t sentiment-api:1.0.0 ./app
docker image inspect sentiment-api:1.0.0 --format '{{.Size}}'
minikube -p sentiment-final image load --overwrite=true sentiment-api:1.0.0
kubectl apply -k ./k8s/app
kubectl -n sentiment rollout status deploy/sentiment-api
```

Установите Traefik и стек мониторинга из официальных Helm-чартов.

```powershell
helm upgrade --install traefik oci://ghcr.io/traefik/helm/traefik `
  --version 42.4.1 -n ingress --create-namespace -f ./k8s/ingress-values.yaml --wait --timeout 5m
helm upgrade --install monitor oci://ghcr.io/prometheus-community/charts/kube-prometheus-stack `
  --version 79.12.0 -n monitoring --create-namespace -f ./k8s/monitoring/values.yaml --wait --timeout 8m
kubectl apply -k ./k8s/monitoring
kubectl -n sentiment get deployment,pods,services,ingress,hpa
```

Deployment начинает с трёх реплик. Service типа LoadBalancer обслуживает порт HTTP. Traefik принимает запросы на `/api`, получает список готовых подов через Service и распределяет HTTP-запросы между ними. Actuator слушает отдельный порт 8081, который Prometheus опрашивает через `ServiceMonitor`. Metrics Server предоставляет Kubernetes метрики CPU для HPA. CPU-цель 60% рассчитывается от запроса на 50 мCPU, то есть составляет в среднем 30 мCPU на под.

## Проверка API и балансировки

Для команды в отдельном окне задайте путь к kubeconfig из шага развёртывания. Оставьте проброс порта запущенным.

```powershell
kubectl -n ingress port-forward svc/traefik 18081:80 --address 127.0.0.1
```

```powershell
curl.exe -i 'http://127.0.0.1:18081/api/sentiment?text=hello'
curl.exe -G --data-urlencode 'text=This was a horrible and disappointing experience' `
  http://127.0.0.1:18081/api/sentiment
curl.exe -i 'http://127.0.0.1:18081/api/sentiment'
1..24 | ForEach-Object {
  (Invoke-WebRequest 'http://127.0.0.1:18081/api/sentiment?text=hello' -DisableKeepAlive).Headers['X-Served-By'][0]
} | Group-Object | Select-Object Count, Name
```

Запрос `hello` возвращает `{"sentiment":"positive"}`. Пустой или отсутствующий параметр и текст длиннее 2000 символов дают HTTP 400. Заголовок `X-Served-By` содержит имя пода, который обработал запрос. Для прямого доступа через Service LoadBalancer запустите `minikube -p sentiment-final tunnel` и проверьте адрес в `kubectl -n sentiment get svc sentiment-api`. В Windows с драйвером Docker альтернативный локальный URL выводится командой `minikube -p sentiment-final service -n sentiment sentiment-api --url`.

## Мониторинг и нагрузка

Откройте отдельные окна для пробросов с тем же kubeconfig.

```powershell
kubectl -n monitoring port-forward svc/lab-grafana 13000:80 --address 127.0.0.1
kubectl -n monitoring port-forward svc/lab-monitor-prometheus 19091:9090 --address 127.0.0.1
```

Дашборд [Sentiment API · Minikube](http://127.0.0.1:13000/d/sentiment-k8s) показывает RPS, p95 задержки, требуемые и доступные реплики, CPU подов, распределение результатов классификации и доступные цели Actuator. Локальный просмотр Grafana настроен в роли Viewer. В [Prometheus](http://127.0.0.1:19091/targets) у `serviceMonitor/monitoring/sentiment-api/0` видна отдельная цель для каждой готовой реплики.

Перед запуском нагрузки дождитесь численного значения CPU в HPA и трёх готовых реплик. Нагрузочный Job обращается к приложению через Traefik внутри кластера.

```powershell
kubectl -n sentiment get hpa -w
# В другом окне
kubectl apply -f ./k8s/load.yaml
kubectl -n sentiment logs -f job/sentiment-load
kubectl -n sentiment describe hpa sentiment-api
```

Для повторного эксперимента удалите завершённый Job `kubectl -n sentiment delete job sentiment-load` и снова примените `k8s/load.yaml`. После окончания теста наблюдайте HPA ещё несколько минут. Окно стабилизации уменьшения задано на 90 секунд, а появление готовых подов и обновление метрик зависят от времени старта и сбора метрик.

## Данные и обучение

Распаковывать архив руками не требуется. Загрузите [Sentiment Labelled Sentences](https://doi.org/10.24432/C57604) и запустите тренер, если нужно воспроизвести веса. Приложение уже содержит готовый `model.tsv`.

```powershell
curl.exe -fL -o .runtime/uci-sentiment.zip 'https://archive.ics.uci.edu/static/public/331/sentiment+labelled+sentences.zip'
python model/train.py .runtime/uci-sentiment.zip app/src/main/resources/model.tsv
```

Классификатор использует наличие униграмм и биграмм. После удаления повторяющихся наборов признаков отзывы разделены по источнику и метке с фиксированным seed. Для воспроизведения примера из задания к обучающей части добавлено семь приветствий. На 591 отложенном отзыве бинарная accuracy составила 83,42%. При пороге воздержания 0,30 модель классифицирует 91,54% примеров, точность на них составляет 85,95%. Отложенная выборка содержит только положительные и отрицательные метки. Отдельная метрика качества нейтрального класса и перенос на другие языки в эксперимент не входят.

Источник данных [D. Kotzias, Sentiment Labelled Sentences, UCI, 2015](https://doi.org/10.24432/C57604), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Связанная статья [From Group to Individual Labels using Deep Features](https://doi.org/10.1145/2783258.2783380).

## Остановка

Остановите пробросы портов через Ctrl+C. Для остановки учебного кластера выполните `minikube -p sentiment-final stop` с переменными из раздела развёртывания.
