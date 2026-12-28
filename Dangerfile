# frozen_string_literal: true

github.dismiss_out_of_range_messages

# `files: []` forces rubocop to scan all files, not just the ones modified in the PR
rubocop.lint(files: [], force_exclusion: true, inline_comment: true, fail_on_inline_comment: true, include_cop_names: true)

manifest_pr_checker.check_gemfile_lock_updated

android_strings_checker.check_strings_do_not_refer_resource

# skip remaining checks if we're in a release-process PR
if github.pr_labels.include?('Releases')
  message('This PR has the `Releases` label: some checks will be skipped.')
  return
end

android_strings_checker.check_existing_strings_not_modified unless github.pr_labels.include?('Allow String Modifications')

view_changes_checker.check

pr_size_checker.check_diff_size(
  max_size: 300,
  file_selector: ->(path) { !path.include?('/src/test') }
)

android_unit_test_checker.check_missing_tests

# Check for PR versions of wordpress-rs
toml_file = 'gradle/libs.versions.toml'
toml_content = File.read(toml_file)
wordpress_rs_match = toml_content.match(/^wordpress-rs\s*=\s*'(.+)'/s)

if wordpress_rs_match
  wordpress_rs_version = wordpress_rs_match[1]
  if wordpress_rs_version.match?(/^\d+-[a-f0-9]+$/)
    failure(
      "This PR includes a PR version of `wordpress-rs` (`#{wordpress_rs_version}`). " \
      'Please merge the corresponding wordpress-rs PR and update to a `trunk` version before merging.'
    )
  end
end

# Check for a PR build of the legacy editor's native libraries
rebuilt_libraries_match = File.read('build.gradle').match(/org\.wordpress\.react-native-libraries\.\w+-pr\d+-[a-f0-9]+/)

if rebuilt_libraries_match
  failure(
    "This PR builds against a PR build of `react-native-libraries-publisher` (`#{rebuilt_libraries_match[0]}`). " \
    'Please merge the corresponding react-native-libraries-publisher PR and update to its group before merging.'
  )
end

# skip remaining checks if the PR is still a Draft
if github.pr_draft?
  message('This PR is still a Draft: some checks will be skipped.')
  return
end

labels_checker.check(
  do_not_merge_labels: ['Do Not Merge'],
  required_labels: [//],
  required_labels_error: 'PR requires at least one label.'
)

# runs the milestone check if this is not a WIP feature and the PR is against the main branch or the release branch
if (github_utils.main_branch? || github_utils.release_branch?) && !github_utils.wip_feature?
  milestone_checker.check_milestone_due_date(days_before_due: 4, report_type_if_no_milestone: :none)
end
