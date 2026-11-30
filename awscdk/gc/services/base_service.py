from aws_cdk import Duration
from aws_cdk import RemovalPolicy
from aws_cdk import aws_iam as iam
from aws_cdk import aws_elasticloadbalancingv2 as elbv2
from aws_cdk import aws_ecs as ecs
from aws_cdk import aws_ecr as ecr
from aws_cdk import aws_ec2 as ec2
from aws_cdk import aws_logs as logs
from datetime import date


class BaseService:
  def createService(self, stack, config, security_group, service, environment, secrets):
      account = config['main']['account_id']
      region  = config['main']['region']
      bucket_name  = config['cloudfront']['bucket_name']
      prefix    = f"{config['main']['resource_prefix']}-{config['main']['tier']}"

      #command = [config[service]['command']] if config.has_option(service, 'command') else None
      if config.has_option(service, 'command'):
          command = [config[service]['command']]
      else:
          command = None

      # Task Definition
      taskDefinition = ecs.FargateTaskDefinition(stack,
          f"{stack.namingPrefix}-{service}-taskDef",
          family=f"{prefix}-{service}",
          cpu=config.getint(service, 'cpu'),
          memory_limit_mib=config.getint(service, 'memory')
      )

      ecr_repo = ecr.Repository.from_repository_arn(
          stack, f"{service}_repo", repository_arn=config[service]['repo']
      )

      log_group = logs.LogGroup(
          stack,
          f"{stack.namingPrefix}-{service}-log-group",
          retention=logs.RetentionDays.ONE_MONTH,
          removal_policy=RemovalPolicy.DESTROY,
      )

      taskDefinition.add_container(
          service,
          image=ecs.ContainerImage.from_ecr_repository(repository=ecr_repo, tag=config[service]['image']),
          cpu=config.getint(service, 'cpu'),
          memory_limit_mib=config.getint(service, 'memory'),
          port_mappings=[ecs.PortMapping(
              app_protocol=ecs.AppProtocol.http,
              container_port=config.getint(service, 'port'),
              name=service
          )],
          command=command,
          environment=environment,
          secrets=secrets,
          logging=ecs.LogDrivers.aws_logs(
              stream_prefix=f"{stack.namingPrefix}-{service}",
              log_group=log_group,
          )
      )

      # IAM Policies
      policies = [
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=["ecs:ExecuteCommand"],
              resources=[f"arn:aws:ecs:{region}:{account}:cluster/*"] 
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=[
                  "ecr:UploadLayerPart", "ecr:PutImage", "ecr:BatchCheckLayerAvailability",
                  "ecr:BatchGetImage", "ecr:CompleteLayerUpload", "ecr:DescribeRepositories",
                  "ecr:GetDownloadUrlForLayer", "ecr:GetLifecyclePolicy", "ecr:GetRepositoryPolicy",
                  "ecr:InitiateLayerUpload", "ecr:ListTagsForResource"
              ],
              resources=["arn:aws:ecr:us-east-1:986019062625:repository/*"]
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=[
                  "ecr:GetAuthorizationToken", "logs:CreateLogGroup", "logs:CreateLogStream",
                  "ssmmessages:CreateControlChannel", "ssmmessages:CreateDataChannel",
                  "ssmmessages:OpenControlChannel", "ssmmessages:OpenDataChannel"
              ],
              resources=["*"]
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=["logs:PutLogEvents"],
              resources=[f"arn:aws:logs:*:{account}:log-group:*:log-stream:*"]
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=["kms:Decrypt", "kms:GenerateDataKey"],
              resources=[f"arn:aws:kms:{region}:{account}:key/*"]
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=[
                  "secretsmanager:DescribeSecret", "secretsmanager:GetResourcePolicy",
                  "secretsmanager:GetSecretValue", "secretsmanager:ListSecretVersionIds",
                  "secretsmanager:ListSecrets"
              ],
              resources=[f"arn:aws:secretsmanager:{region}:{account}:secret/*"]
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=["es:ESHttp*"],
              resources=[f"arn:aws:es:*:{account}:domain/*"]
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=["s3:ListBucket", "s3:DeleteObject", "s3:GetObject", "s3:PutObject"],
              resources=[f"arn:aws:s3:::{bucket_name}", f"arn:aws:s3:::{bucket_name}/*"]
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=["elasticfilesystem:DescribeFileSystems", "elasticfilesystem:DescribeMountTargets"],
              resources=["*"]
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=[
                  "elasticfilesystem:ClientMount", "elasticfilesystem:ClientRootAccess",
                  "elasticfilesystem:ClientWrite"
              ],
              resources=["arn:aws:elasticfilesystem:*:*:file-system/*"]
          ),
          iam.PolicyStatement(
              effect=iam.Effect.ALLOW,
              actions=["sqs:*"],
              resources=[f"arn:aws:sqs:{region}:{account}:*"]
          ),
      ]

      for policy in policies:
          taskDefinition.task_role.add_to_policy(policy)
          taskDefinition.execution_role.add_to_policy(policy)


      # ECS Service
      ecsService = ecs.FargateService(stack,
          f"{stack.namingPrefix}-{service}-service",
          service_name=f"{prefix}-{service}",
          cluster=stack.ECSCluster,
          task_definition=taskDefinition,
          enable_execute_command=True,
          min_healthy_percent=50,
          max_healthy_percent=200,
          circuit_breaker=ecs.DeploymentCircuitBreaker(enable=True, rollback=True),
          vpc_subnets=ec2.SubnetSelection(subnet_type=ec2.SubnetType.PRIVATE_WITH_EGRESS),
          security_groups=security_group
      )

      # ALB
      ecsTarget = stack.listener.add_targets(f"ECS-{service}-Target",
          port=config.getint(service, 'port'),
          protocol=elbv2.ApplicationProtocol.HTTP,
          target_group_name=f"{prefix}-{service}",
          health_check=elbv2.HealthCheck(
              path=config[service]['health_check_path'],
              timeout=Duration.seconds(config.getint(service, 'health_check_timeout')),
              interval=Duration.seconds(config.getint(service, 'health_check_interval')),
          ) if config.has_option(service, 'health_check_timeout') else elbv2.HealthCheck(
              path=config[service]['health_check_path']
          ),
          targets=[ecsService]
      )

      elbv2.ApplicationListenerRule(stack, id=f"alb-{service}-rule",
          conditions=[elbv2.ListenerCondition.path_patterns(config[service]['path'].split(','))],
          priority=config.getint(service, 'priority_rule_number'),
          listener=stack.listener,
          target_groups=[ecsTarget]
      )

      # Extra health checks: an ALB target group supports only ONE health check path,
      # so each additional endpoint gets its own target group attached to the same ECS service.
      # ECS only keeps a task running if it is healthy in ALL attached target groups.
      if config.has_option(service, 'extra_health_check_paths'):
          extra_paths = [p.strip() for p in config[service]['extra_health_check_paths'].split(',') if p.strip()]
          extra_priorities = [int(p) for p in config[service]['extra_health_check_priorities'].split(',')]
          if len(extra_paths) != len(extra_priorities):
              raise ValueError(f"[{service}] extra_health_check_paths and extra_health_check_priorities must have the same number of entries")

          # Optional short names used as the target group suffix, e.g. mem,os -> gen-dev-cdk-backend-mem
          if config.has_option(service, 'extra_health_check_names'):
              extra_names = [n.strip() for n in config[service]['extra_health_check_names'].split(',') if n.strip()]
              if len(extra_names) != len(extra_paths):
                  raise ValueError(f"[{service}] extra_health_check_names must have the same number of entries as extra_health_check_paths")
          else:
              extra_names = [None] * len(extra_paths)

          for hc_path, hc_priority, hc_short in zip(extra_paths, extra_priorities, extra_names):
              hc_name = hc_path.strip('/').replace('/', '-')            # e.g. health-memgraph
              tg_suffix = hc_short or (hc_name[len('health-'):] if hc_name.startswith('health-') else hc_name)
              tg_name = f"{prefix}-{service}-{tg_suffix}"               # e.g. gen-dev-cdk-backend-memgraph
              if len(tg_name) > 32:
                  raise ValueError(f"Target group name '{tg_name}' is {len(tg_name)} chars; AWS limit is 32")
              stack.listener.add_targets(f"ECS-{service}-{hc_name}-Target",
                  port=config.getint(service, 'port'),
                  protocol=elbv2.ApplicationProtocol.HTTP,
                  target_group_name=tg_name,
                  health_check=elbv2.HealthCheck(
                      path=hc_path,
                      timeout=Duration.seconds(config.getint(service, 'health_check_timeout')),
                      interval=Duration.seconds(config.getint(service, 'health_check_interval')),
                  ) if config.has_option(service, 'health_check_timeout') else elbv2.HealthCheck(path=hc_path),
                  # a listener rule is required to associate the target group with the ALB
                  conditions=[elbv2.ListenerCondition.path_patterns([hc_path])],
                  priority=hc_priority,
                  targets=[ecsService]
              )
