import hudson.plugins.git.BranchSpec
import hudson.plugins.git.GitSCM
import hudson.plugins.git.UserRemoteConfig
import hudson.triggers.SCMTrigger
import jenkins.model.Jenkins
import org.jenkinsci.plugins.workflow.cps.CpsScmFlowDefinition
import org.jenkinsci.plugins.workflow.job.WorkflowJob

def required = { String name ->
    def value = System.getenv(name)?.trim()
    if (!value) {
        throw new IllegalStateException("${name} is required to create the pipeline job")
    }
    value
}

def instance = Jenkins.get()
def jobName = required('JENKINS_JOB_NAME')

if (instance.getItem(jobName) == null) {
    def repositoryPrivate = required('GITHUB_REPOSITORY_PRIVATE').toBoolean()
    def token = System.getenv('GITHUB_TOKEN')?.trim()
    if (repositoryPrivate && !token) {
        throw new IllegalStateException('GITHUB_TOKEN is required in .env when GITHUB_REPOSITORY_PRIVATE=true')
    }

    def credentialsId = token ? required('GITHUB_CREDENTIALS_ID') : null
    def remote = new UserRemoteConfig(required('GITHUB_REPO_URL'), null, null, credentialsId)
    def scm = new GitSCM(
        [remote],
        [new BranchSpec(required('GITHUB_BRANCH'))],
        false,
        [],
        null,
        null,
        []
    )
    def job = instance.createProject(WorkflowJob, jobName)
    job.setDefinition(new CpsScmFlowDefinition(scm, 'Jenkinsfile'))
    job.addTrigger(new SCMTrigger(required('JENKINS_SCM_POLL')))
    job.save()
}
